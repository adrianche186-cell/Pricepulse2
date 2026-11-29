package com.adrian.pricepulse.data.repo

import com.adrian.pricepulse.data.dao.ProductDao
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import com.adrian.pricepulse.data.entity.ProductEntity
import com.adrian.pricepulse.data.scraper.ScrapedProduct
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToLong

class ProductRepository(
    private val dao: ProductDao
) {

    fun observeProducts(): Flow<List<ProductEntity>> {
        return dao.observeProducts()
    }

    suspend fun getProductById(id: Long): ProductEntity? {
        return dao.getProductById(id)
    }

    suspend fun getAllProducts(): List<ProductEntity> {
        return dao.getAllProducts()
    }

    suspend fun getFullHistory(productId: Long): List<PriceHistoryEntity> {
        return dao.getFullHistory(productId)
    }

    suspend fun insertHistory(history: PriceHistoryEntity): Long {
        return dao.insertHistory(history)
    }

    suspend fun addProduct(url: String): Long {
        val normalizedUrl = normalizeUrl(url)
        val existing = dao.getByUrl(normalizedUrl)

        if (existing != null) {
            return existing.id
        }

        val id = dao.insertProduct(ProductEntity(url = normalizedUrl))
        return if (id > 0L) id else dao.getByUrl(normalizedUrl)?.id ?: id
    }

    suspend fun addProductFromScrape(url: String, data: ScrapedProduct): Long {
        val normalizedUrl = normalizeUrl(url)
        val existing = dao.getByUrl(normalizedUrl)

        if (existing != null) {
            return existing.id
        }

        val now = System.currentTimeMillis()

        val priceLong = data.priceValue
            ?.takeIf { it > 0.0 }
            ?.let { (it * 100.0).roundToLong() }

        val cleanedSku = cleanIdentity(data.sku)
        val cleanedEan = cleanIdentity(data.ean)
        val cleanedMpn = cleanIdentity(data.mpn)
        val cleanedBrand = cleanLabel(data.brand)
        val cleanedModel = cleanLabel(data.model)

        val hasComparableIdentity =
            !cleanedSku.isNullOrBlank() ||
                    !cleanedEan.isNullOrBlank() ||
                    !cleanedMpn.isNullOrBlank() ||
                    (!cleanedBrand.isNullOrBlank() && !cleanedModel.isNullOrBlank())

        val product = ProductEntity(
            url = normalizedUrl,
            title = data.title?.takeIf { it.isNotBlank() } ?: "Unknown Product",
            imageUrl = data.imageUrl,
            currentPrice = priceLong,
            lowestPrice = priceLong,
            previousPrice = null,
            currency = data.currency?.takeIf { it.isNotBlank() } ?: "RON",
            inStock = data.inStock ?: true,

            sku = cleanedSku,
            ean = cleanedEan,
            mpn = cleanedMpn,
            brand = cleanedBrand,
            model = cleanedModel,

            notifyDropPercent = 10,
            checkIntervalHours = 6,
            lastChecked = now,

            compareEnabled = hasComparableIdentity,
            hasCompareResults = false,
            compareLastChecked = 0L,
            compareIntervalHours = 12
        )

        val insertedId = dao.insertProduct(product)
        val id = if (insertedId > 0L) insertedId else return dao.getByUrl(normalizedUrl)?.id ?: insertedId

        if (priceLong != null) {
            dao.insertHistory(
                PriceHistoryEntity(
                    productId = id,
                    price = priceLong,
                    currency = product.currency,
                    timestamp = now
                )
            )
        }

        return id
    }

    suspend fun updateProduct(product: ProductEntity): Int {
        return dao.updateProduct(product)
    }

    suspend fun deleteProduct(id: Long) {
        dao.deleteCompareResults(id)
        dao.deleteHistoryForProduct(id)
        dao.deleteProductById(id)
    }

    suspend fun updateSettings(
        id: Long,
        targetPrice: Long?,
        notifyDropPercent: Int,
        groupName: String?
    ) {
        val product = dao.getProductById(id) ?: return
        dao.updateProduct(
            product.copy(
                targetPrice = targetPrice?.takeIf { it > 0L },
                notifyDropPercent = notifyDropPercent.coerceIn(1, 90),
                groupName = groupName?.trim()?.takeIf { it.isNotBlank() }
            )
        )
    }

    /** CSV: product_url,title,group,timestamp_iso,price,currency (un rand per punct de istoric). */
    suspend fun buildExportCsv(): String {
        val products = dao.getAllProducts()
        val history = dao.getAllHistory().groupBy { it.productId }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)

        fun esc(v: String?): String {
            val x = v.orEmpty()
            return if (x.any { it == ',' || it == '"' || it == '\n' }) "\"" + x.replace("\"", "\"\"") + "\"" else x
        }

        val sb = StringBuilder("product_url,title,group,timestamp,price,currency\n")
        for (p in products) {
            val rows = history[p.id].orEmpty()
            if (rows.isEmpty()) {
                sb.append("${esc(p.url)},${esc(p.title)},${esc(p.groupName)},,,${esc(p.currency)}\n")
            } else {
                for (h in rows) {
                    sb.append(
                        "${esc(p.url)},${esc(p.title)},${esc(p.groupName)}," +
                            "${fmt.format(java.util.Date(h.timestamp))}," +
                            "${"%.2f".format(java.util.Locale.US, h.price / 100.0)},${esc(h.currency)}\n"
                    )
                }
            }
        }
        return sb.toString()
    }

    suspend fun updateInterval(id: Long, hours: Int) {
        val product = dao.getProductById(id) ?: return

        dao.updateProduct(
            product.copy(
                checkIntervalHours = hours
            )
        )
    }

    private fun cleanIdentity(value: String?): String? {
        return value
            ?.trim()
            ?.replace(Regex("""\s+"""), "")
            ?.takeIf { it.isNotBlank() }
    }

    private fun cleanLabel(value: String?): String? {
        return value
            ?.trim()
            ?.replace(Regex("""\s+"""), " ")
            ?.takeIf { it.isNotBlank() }
    }

    private val trackingParams = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "igshid", "mc_cid", "mc_eid",
        "ref", "ref_", "tag", "affid", "aff_id", "campaign", "cmpid"
    )

    /**
     * Elimina #fragment, trailing slash si parametrii de tracking (utm_*, fbclid etc.),
     * dar pastreaza restul query-ului: unele magazine identifica produsul prin ?id=...
     */
    fun normalizeUrl(url: String): String {
        var normalized = url.trim()
        if (normalized.isBlank()) return normalized

        val hashIndex = normalized.indexOf('#')
        if (hashIndex >= 0) normalized = normalized.substring(0, hashIndex)

        val queryIndex = normalized.indexOf('?')
        var base = if (queryIndex >= 0) normalized.substring(0, queryIndex) else normalized
        val query = if (queryIndex >= 0) normalized.substring(queryIndex + 1) else ""

        val keptParams = query.split('&')
            .filter { it.isNotBlank() }
            .filterNot { param ->
                val key = param.substringBefore('=').lowercase()
                key.startsWith("utm_") || key in trackingParams
            }

        while (base.endsWith("/")) base = base.dropLast(1)

        return if (keptParams.isEmpty()) base else base + "?" + keptParams.joinToString("&")
    }
}
