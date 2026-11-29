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
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import com.adrian.pricepulse.data.entity.ProductEntity
import com.adrian.pricepulse.data.scraper.HtmlFetcher
import com.adrian.pricepulse.data.scraper.ProductParser
import com.adrian.pricepulse.data.scraper.ScrapeResult
import com.adrian.pricepulse.data.scraper.UniversalScraper
import com.adrian.pricepulse.data.scraper.WebViewFetcher
import com.adrian.pricepulse.notifications.NotificationHelper
import com.adrian.pricepulse.widget.PriceWidgetProvider
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

class PriceCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val dao = PricePulseDatabase.get(appContext).productDao()

    private val scraper = UniversalScraper(HtmlFetcher())
    private val parser = ProductParser(listOf(scraper))

    override suspend fun doWork(): Result {
        return try {
            val onlyProductId = inputData.getLong(KEY_PRODUCT_ID, NO_PRODUCT_ID)
            val forceAll = inputData.getBoolean(KEY_FORCE_ALL, false)

            val productsToProcess = resolveProductsToProcess(
                onlyProductId = onlyProductId,
                forceAll = forceAll
            )

            for (product in productsToProcess) {
                // un produs care esueaza nu trebuie sa opreasca restul
                try {
                    processProduct(product)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    scheduleRetry(product.id)
                }
            }

            PriceWidgetProvider.refresh(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private suspend fun resolveProductsToProcess(
        onlyProductId: Long,
        forceAll: Boolean
    ): List<ProductEntity> {
        return when {
            onlyProductId > 0L -> {
                val single = dao.getProductById(onlyProductId)
                if (single != null) listOf(single) else emptyList()
            }

            forceAll -> dao.getAllProducts()

            else -> dao.getDueProducts(System.currentTimeMillis())
        }
    }

    /**
     * 1) HTTP + Jsoup (rapid)
     * 2) daca nu avem pret (pagini JavaScript) -> WebView ascuns
     */
    private suspend fun fetchWithFallback(url: String): ScrapeResult? {
        val first = try {
            parser.parse(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val hasPrice = first is ScrapeResult.Success && first.data.priceValue != null
        if (hasPrice) return first

        val rendered = try {
            val html = WebViewFetcher.fetch(applicationContext, url)
            if (html.isBlank()) null else scraper.scrapeHtml(url, html)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        return if (rendered is ScrapeResult.Success && rendered.data.priceValue != null) {
            rendered
        } else {
            first ?: rendered
        }
    }

    private suspend fun processProduct(product: ProductEntity) {
        val now = System.currentTimeMillis()

        var scrapeResult = fetchWithFallback(product.url)
        val firstPrice = (scrapeResult as? ScrapeResult.Success)?.data?.priceValue
        val stored = product.currentPrice
        if (firstPrice != null && stored != null && stored > 0 && kotlin.math.abs(firstPrice * 100 - stored) / stored > 0.45) {
            val second = fetchWithFallback(product.url)
            val secondPrice = (second as? ScrapeResult.Success)?.data?.priceValue
            if (secondPrice == null || kotlin.math.abs(firstPrice - secondPrice) > 0.02) {
                scheduleRetry(product.id)
                return
            }
            scrapeResult = second
        }

        if (scrapeResult !is ScrapeResult.Success) {
            dao.updateProduct(product.copy(lastChecked = now))
            scheduleRetry(product.id)
            return
        }

        val scraped = scrapeResult.data
        val oldPrice = product.currentPrice
        val newCurrency = scraped.currency ?: product.currency
        val newPriceCents = scraped.priceValue
            ?.takeIf { it > 0.0 }
            ?.let { (it * 100.0).roundToLong() }

        val newInStock = scraped.inStock ?: product.inStock

        // completam identitatea daca lipsea (produse adaugate fara scrape reusit)
        val sku = product.sku ?: clean(scraped.sku)
        val ean = product.ean ?: clean(scraped.ean)
        val mpn = product.mpn ?: clean(scraped.mpn)
        val brand = product.brand ?: scraped.brand?.trim()?.takeIf { it.isNotBlank() }
        val model = product.model ?: scraped.model?.trim()?.takeIf { it.isNotBlank() }
        val hasIdentity = !sku.isNullOrBlank() || !ean.isNullOrBlank() || !mpn.isNullOrBlank() ||
            (!brand.isNullOrBlank() && !model.isNullOrBlank())
        val enableCompareNow = !product.compareEnabled && hasIdentity

        val updatedProduct = product.copy(
            title = scraped.title ?: product.title,
            imageUrl = scraped.imageUrl ?: product.imageUrl,
            currency = newCurrency,
            inStock = newInStock,
            sku = sku,
            ean = ean,
            mpn = mpn,
            brand = brand,
            model = model,
            compareEnabled = product.compareEnabled || hasIdentity,
            previousPrice = resolvePreviousPrice(
                currentStoredPrice = product.currentPrice,
                newPriceCents = newPriceCents,
                currentStoredPreviousPrice = product.previousPrice
            ),
            currentPrice = newPriceCents ?: product.currentPrice,
            lowestPrice = listOfNotNull(product.lowestPrice, newPriceCents).minOrNull(),
            lastChecked = now
        )

        dao.updateProduct(updatedProduct)

        // Istoric doar cand avem un pret nou citit si diferit de ultimul punct salvat
        if (newPriceCents != null) {
            val last = dao.getLastHistory(updatedProduct.id)
            if (last == null || last.price != newPriceCents) {
                dao.insertHistory(
                    PriceHistoryEntity(
                        productId = updatedProduct.id,
                        price = newPriceCents,
                        currency = updatedProduct.currency,
                        timestamp = now
                    )
                )
            }
        }

        notifyAlerts(
            before = product,
            after = updatedProduct,
            oldPrice = oldPrice,
            newPriceCents = newPriceCents,
            now = now
        )

        if (enableCompareNow) {
            scheduleCompare(updatedProduct.id)
        }

        scheduleNextProductCheck(updatedProduct)
    }

    // =========================
    // ALERTS
    // =========================

    private suspend fun notifyAlerts(
        before: ProductEntity,
        after: ProductEntity,
        oldPrice: Long?,
        newPriceCents: Long?,
        now: Long
    ) {
        // 1) revenire in stoc
        if (!before.inStock && after.inStock) {
            NotificationHelper.notifyPriceDrop(
                context = applicationContext,
                notificationId = (after.id.toInt() + STOCK_NOTIFICATION_OFFSET),
                productId = after.id,
                title = "Back in stock: ${after.title}",
                text = newPriceCents?.let { "Now ${formatPrice(it, after.currency)}" }
                    ?: "The product is available again."
            )
        }

        if (oldPrice == null || newPriceCents == null || newPriceCents >= oldPrice) return

        val dropPercent =
            ((oldPrice - newPriceCents).toDouble() / oldPrice.toDouble()) * 100.0

        // 2) pret tinta atins (prima data cand trecem sub tinta)
        val target = after.targetPrice
        val targetJustReached = target != null && newPriceCents <= target && oldPrice > target

        // 3) scadere peste pragul utilizatorului
        val dropAboveThreshold = dropPercent >= after.notifyDropPercent

        if (!targetJustReached && !dropAboveThreshold) return

        val title = if (targetJustReached) {
            "Target reached: ${after.title}"
        } else {
            "Price drop: ${after.title}"
        }

        val warning = fakeDiscountWarning(after.id, newPriceCents, now)

        val text = buildString {
            append("↓ ${dropPercent.toInt()}% (")
            append(formatPrice(oldPrice, after.currency))
            append(" → ")
            append(formatPrice(newPriceCents, after.currency))
            append(")")
            if (targetJustReached && target != null) {
                append("\nYour target: ${formatPrice(target, after.currency)}")
            }
            if (after.lowestPrice != null && newPriceCents <= after.lowestPrice) {
                append("\nLowest price seen so far")
            }
            if (warning != null) append("\n⚠ $warning")
        }

        NotificationHelper.notifyPriceDrop(
            context = applicationContext,
            notificationId = after.id.toInt(),
            productId = after.id,
            title = title,
            text = text
        )
    }

    /**
     * Euristica pentru "reducere falsa": daca in ultimele 30 de zile pretul a mai fost la
     * acelasi nivel (sau mai mic) inainte de crestere, reducerea e doar o revenire.
     */
    private suspend fun fakeDiscountWarning(
        productId: Long,
        newPriceCents: Long,
        now: Long
    ): String? {
        val since = now - 30L * 24L * 3600L * 1000L
        val history = dao.getHistorySince(productId, since) // DESC
        val earlier = history.drop(1) // fara punctul curent
        val match = earlier.firstOrNull { it.price <= (newPriceCents * 1.02).toLong() }
            ?: return null
        val days = ((now - match.timestamp) / (24L * 3600L * 1000L)).toInt()
        return "Same price was seen ${if (days <= 0) "today" else "$days days ago"} — may not be a real discount"
    }

    // =========================
    // SCHEDULING
    // =========================

    private fun scheduleCompare(productId: Long) {
        val request = OneTimeWorkRequestBuilder<CompareCheckWorker>()
            .setInitialDelay(1, TimeUnit.MINUTES)
            .setInputData(workDataOf(CompareCheckWorker.KEY_PRODUCT_ID to productId))
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            CompareCheckWorker.compareWorkName(productId),
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun scheduleNextProductCheck(product: ProductEntity) {
        val delayMillis = product.checkIntervalHours
            .coerceAtLeast(1)
            .toLong() * 60L * 60L * 1000L

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<PriceCheckWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_PRODUCT_ID to product.id))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            productWorkName(product.id),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun scheduleRetry(productId: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<PriceCheckWorker>()
            .setConstraints(constraints)
            .setInitialDelay(5, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_PRODUCT_ID to productId))
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            productWorkName(productId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private fun resolvePreviousPrice(
        currentStoredPrice: Long?,
        newPriceCents: Long?,
        currentStoredPreviousPrice: Long?
    ): Long? {
        return when {
            newPriceCents == null -> currentStoredPreviousPrice
            currentStoredPrice == null -> currentStoredPreviousPrice
            newPriceCents != currentStoredPrice -> currentStoredPrice
            else -> currentStoredPreviousPrice
        }
    }

    private fun clean(value: String?): String? =
        value?.trim()?.replace(Regex("""\s+"""), "")?.takeIf { it.isNotBlank() }

    private fun formatPrice(cents: Long, currency: String): String =
        String.format("%.2f %s", cents / 100.0, currency)

    companion object {
        const val KEY_PRODUCT_ID = "productId"
        const val KEY_FORCE_ALL = "forceAll"
        private const val NO_PRODUCT_ID = -1L
        private const val STOCK_NOTIFICATION_OFFSET = 1_000_000

        fun productWorkName(productId: Long): String {
            return "pricepulse_product_check_$productId"
        }
    }
}
