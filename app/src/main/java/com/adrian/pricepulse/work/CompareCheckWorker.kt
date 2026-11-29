package com.adrian.pricepulse.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.adrian.pricepulse.data.db.PricePulseDatabase
import com.adrian.pricepulse.data.entity.CompareResultEntity
import com.adrian.pricepulse.data.entity.ProductEntity
import com.adrian.pricepulse.data.scraper.HtmlFetcher
import com.adrian.pricepulse.data.scraper.ProductParser
import com.adrian.pricepulse.data.scraper.ScrapeResult
import com.adrian.pricepulse.data.scraper.UniversalScraper
import com.adrian.pricepulse.data.scraper.StoreSearcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

class CompareCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val dao = PricePulseDatabase.get(appContext).productDao()

    private val fetcher = HtmlFetcher()
    private val searcher = StoreSearcher(fetcher)
    private val parser = ProductParser(
        listOf(
            UniversalScraper(fetcher)
        )
    )

    override suspend fun doWork(): Result {
        return try {
            val productId = inputData.getLong(KEY_PRODUCT_ID, NO_PRODUCT_ID)
            if (productId <= 0L) return Result.failure()

            val product = dao.getProductById(productId) ?: return Result.failure()

            val now = System.currentTimeMillis()

            if (!product.compareEnabled || searchTerm(product).isBlank()) {
                dao.deleteCompareResults(product.id)
                dao.updateProduct(
                    product.copy(
                        hasCompareResults = false,
                        compareLastChecked = now
                    )
                )
                scheduleNextCompareCheck(
                    productId = product.id,
                    intervalHours = product.compareIntervalHours
                )
                return Result.success()
            }

            val results = searchAcrossStores(
                product = product,
                checkedAt = now
            )

            dao.deleteCompareResults(product.id)

            if (results.isNotEmpty()) {
                dao.insertCompareResults(results)
            }

            dao.updateProduct(
                product.copy(
                    hasCompareResults = results.isNotEmpty(),
                    compareLastChecked = now
                )
            )

            scheduleNextCompareCheck(
                productId = product.id,
                intervalHours = product.compareIntervalHours
            )

            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    /** Cel mai fiabil identificator pentru cautare: EAN > MPN > SKU. */
    private fun searchTerm(product: ProductEntity): String =
        listOf(product.ean, product.mpn, product.sku)
            .firstOrNull { !it.isNullOrBlank() }
            .orEmpty()

    private suspend fun searchAcrossStores(
        product: ProductEntity,
        checkedAt: Long
    ): List<CompareResultEntity> = coroutineScope {
        val encoded = urlEncode(searchTerm(product))

        val stores = listOf(
            StoreTarget("eMAG", "https://www.emag.ro/search/$encoded"),
            StoreTarget("Altex", "https://altex.ro/cauta/?q=$encoded"),
            StoreTarget("PC Garage", "https://www.pcgarage.ro/cauta/$encoded"),
            StoreTarget("CEL", "https://www.cel.ro/cauta/$encoded"),
            StoreTarget("evoMAG", "https://www.evomag.ro/cauta/$encoded"),
            StoreTarget("Flanco", "https://www.flanco.ro/catalogsearch/result/?q=$encoded"),
            StoreTarget("Vexio", "https://www.vexio.ro/search/$encoded/"),
            StoreTarget("ForIT", "https://www.forit.ro/?q=$encoded"),
            StoreTarget("Media Galaxy", "https://mediagalaxy.ro/cauta/?q=$encoded"),
            StoreTarget("IT Galaxy", "https://www.itgalaxy.ro/cauta/$encoded"),
            StoreTarget("Amazon", "https://www.amazon.de/s?k=$encoded")
        )

        // max 4 magazine in paralel, cu timeout per magazin
        val gate = Semaphore(4)
        stores.map { store ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    withTimeoutOrNull(STORE_TIMEOUT_MS) {
                        searchSingleStore(store, product, checkedAt)
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    /**
     * 1) pagina de cautare -> linkuri candidate de produs
     * 2) scrape pe pagina produsului
     * 3) accept doar daca EAN / MPN / SKU coincid cu produsul urmarit
     */
    private suspend fun searchSingleStore(
        store: StoreTarget,
        product: ProductEntity,
        checkedAt: Long
    ): CompareResultEntity? = withContext(Dispatchers.IO) {
        try {
            val terms = listOfNotNull(product.ean, product.mpn, product.sku)
            val links = searcher.candidateProductLinks(store.searchUrl, terms)

            for (link in links) {
                ensureActive()
                val scrape = parser.parse(link)
                if (scrape !is ScrapeResult.Success) continue

                val data = scrape.data
                if (!sameProduct(product, data.ean, data.mpn, data.sku)) continue

                val priceMinor = data.priceValue
                    ?.takeIf { it > 0.0 }
                    ?.let { (it * 100.0).roundToLong() }
                    ?: continue

                return@withContext CompareResultEntity(
                    productId = product.id,
                    storeName = store.storeName,
                    title = data.title,
                    url = link, // linkul real al produsului, nu al cautarii
                    imageUrl = data.imageUrl,
                    price = priceMinor,
                    currency = data.currency?.takeIf { it.isNotBlank() } ?: product.currency,
                    matchedSku = data.sku,
                    matchedEan = data.ean,
                    matchedMpn = data.mpn,
                    matchedBrand = data.brand ?: product.brand,
                    matchedModel = data.model ?: product.model,
                    lastChecked = checkedAt
                )
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun sameProduct(
        product: ProductEntity,
        ean: String?,
        mpn: String?,
        sku: String?
    ): Boolean {
        fun match(a: String?, b: String?): Boolean {
            val x = normalizeSku(a)
            val y = normalizeSku(b)
            return x.isNotBlank() && x == y
        }
        return match(product.ean, ean) || match(product.mpn, mpn) || match(product.sku, sku)
    }

    private fun scheduleNextCompareCheck(
        productId: Long,
        intervalHours: Int
    ) {
        val delayMillis = intervalHours
            .coerceAtLeast(1)
            .toLong() * 60L * 60L * 1000L

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<CompareCheckWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    KEY_PRODUCT_ID to productId
                )
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                10,
                TimeUnit.MINUTES
            )
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            compareWorkName(productId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun normalizeSku(value: String?): String {
        return value
            .orEmpty()
            .trim()
            .uppercase()
            .replace(" ", "")
            .replace("-", "")
            .replace("_", "")
            .replace("/", "")
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name())
    }

    private data class StoreTarget(
        val storeName: String,
        val searchUrl: String
    )

    companion object {
        const val KEY_PRODUCT_ID = "productId"
        private const val NO_PRODUCT_ID = -1L
        private const val STORE_TIMEOUT_MS = 45_000L

        fun compareWorkName(productId: Long): String {
            return "pricepulse_compare_check_$productId"
        }
    }
}