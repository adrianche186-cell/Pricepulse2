package com.adrian.pricepulse.ui.home

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.adrian.pricepulse.data.db.PricePulseDatabase
import com.adrian.pricepulse.data.repo.ProductRepository
import com.adrian.pricepulse.data.scraper.HtmlFetcher
import com.adrian.pricepulse.data.scraper.ProductParser
import com.adrian.pricepulse.data.scraper.ScrapeResult
import com.adrian.pricepulse.data.scraper.UniversalScraper
import com.adrian.pricepulse.work.CompareCheckWorker
import com.adrian.pricepulse.work.PriceCheckWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = ProductRepository(
        PricePulseDatabase.get(app).productDao()
    )

    private val parser = ProductParser(
        listOf(
            UniversalScraper(HtmlFetcher())
        )
    )

    private val ticker = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1000)
        }
    }

    private val _sortType = MutableStateFlow(SortType.NEXT_CHECK)
    val sortType: StateFlow<SortType> = _sortType

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val message: SharedFlow<String> = _message

    fun setSortType(type: SortType) {
        _sortType.value = type
    }

    private val _group = MutableStateFlow<String?>(null)
    val selectedGroup: StateFlow<String?> = _group

    fun selectGroup(group: String?) {
        _group.value = group
    }

    val groups: StateFlow<List<String>> = repo.observeProducts()
        .map { list ->
            list.mapNotNull { it.groupName?.takeIf { g -> g.isNotBlank() } }.distinct().sorted()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val products: StateFlow<List<UiProduct>> =
        combine(
            repo.observeProducts(),
            ticker,
            _sortType,
            _group
        ) { entities, now, sort, selectedGroup ->

            val mapped = entities
                .filter { selectedGroup == null || it.groupName == selectedGroup }
                .map { entity ->

                val titleText = when {
                    entity.title.isBlank() -> "Product loading..."
                    entity.title.equals("Sample Product", ignoreCase = true) -> "Product loading..."
                    entity.title.equals("Unknown Product", ignoreCase = true) -> "Product loading..."
                    else -> entity.title
                }

                val currentPriceText = entity.currentPrice?.let {
                    formatPrice(it, entity.currency)
                } ?: "Loading price..."

                val oldPriceText = entity.previousPrice?.let {
                    formatPrice(it, entity.currency)
                }

                val priceChange = buildPriceChange(
                    oldPrice = entity.previousPrice,
                    newPrice = entity.currentPrice
                )

                val hasComparableIdentity = hasComparableIdentity(
                    sku = entity.sku,
                    ean = entity.ean,
                    mpn = entity.mpn,
                    brand = entity.brand,
                    model = entity.model
                )

                UiProduct(
                    id = entity.id,
                    url = entity.url,
                    title = titleText,
                    imageUrl = entity.imageUrl,
                    currentPrice = currentPriceText,
                    oldPrice = oldPriceText,
                    checkIntervalHours = entity.checkIntervalHours,
                    lastChecked = entity.lastChecked,
                    countdownText = buildCountdownText(
                        lastChecked = entity.lastChecked,
                        intervalHours = entity.checkIntervalHours,
                        now = now
                    ),
                    priceChangeText = priceChange?.first,
                    priceDrop = priceChange?.second,
                    sku = entity.sku,
                    ean = entity.ean,
                    mpn = entity.mpn,
                    brand = entity.brand,
                    model = entity.model,
                    hasComparableIdentity = hasComparableIdentity,
                    currentPriceRaw = entity.currentPrice,
                    currency = entity.currency,
                    inStock = entity.inStock,
                    lowestEver = entity.currentPrice != null &&
                        entity.lowestPrice != null &&
                        entity.currentPrice <= entity.lowestPrice &&
                        entity.previousPrice != null,
                    targetText = entity.targetPrice?.let { formatPrice(it, entity.currency) },
                    targetReached = entity.targetPrice != null &&
                        entity.currentPrice != null &&
                        entity.currentPrice <= entity.targetPrice,
                    targetInput = entity.targetPrice?.let { String.format(java.util.Locale.US, "%.2f", it / 100.0) }.orEmpty(),
                    notifyDropPercent = entity.notifyDropPercent,
                    groupName = entity.groupName,
                    compareEnabled = entity.compareEnabled,
                    hasCompareResults = entity.hasCompareResults,
                    compareLastChecked = entity.compareLastChecked,
                    compareIntervalHours = entity.compareIntervalHours,
                    compareCountdownText = buildCompareCountdownText(
                        compareLastChecked = entity.compareLastChecked,
                        intervalHours = entity.compareIntervalHours,
                        now = now,
                        compareEnabled = entity.compareEnabled
                    )
                )
            }

            sortProducts(mapped, sort, now)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun addUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val existing = repo.getAllProducts()
                    .firstOrNull {
                        normalizeUrlForCompare(it.url)
                            .equals(normalizeUrlForCompare(trimmed), ignoreCase = true)
                    }

                if (existing != null) {
                    _message.tryEmit("Product already tracked")
                    return@launch
                }

                when (val result = parser.parse(trimmed)) {
                    is ScrapeResult.Success -> {
                        val id = repo.addProductFromScrape(trimmed, result.data)

                        scheduleProductWorker(
                            productId = id,
                            delayMillis = 0L
                        )

                        val savedProduct = repo.getProductById(id)
                        if (savedProduct?.compareEnabled == true) {
                            scheduleCompareWorker(
                                productId = id,
                                delayMillis = FIRST_COMPARE_DELAY_MILLIS
                            )
                        }

                        _message.tryEmit("Product added")
                    }

                    is ScrapeResult.Error -> {
                        val id = repo.addProduct(trimmed)

                        scheduleProductWorker(
                            productId = id,
                            delayMillis = 0L
                        )

                        _message.tryEmit("Added but scraping failed")
                    }
                }
            } catch (_: Exception) {
                val id = repo.addProduct(trimmed)

                scheduleProductWorker(
                    productId = id,
                    delayMillis = 0L
                )

                _message.tryEmit("Added but scraping failed")
            }
        }
    }

    fun delete(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.deleteProduct(id)

            WorkManager.getInstance(getApplication())
                .cancelUniqueWork(productWorkName(id))

            WorkManager.getInstance(getApplication())
                .cancelUniqueWork(compareWorkName(id))

            _message.tryEmit("Product deleted")
        }
    }

    fun saveSettings(id: Long, targetText: String, percentText: String, groupText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val target = targetText.trim().replace(',', '.').toDoubleOrNull()
                ?.takeIf { it > 0.0 }
                ?.let { (it * 100.0).roundToLong() }
            val percent = percentText.trim().toIntOrNull() ?: 10

            repo.updateSettings(id, target, percent, groupText)
            _message.tryEmit("Settings saved")
        }
    }

    fun exportCsv(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val csv = repo.buildExportCsv()
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("Cannot open file")
                _message.tryEmit("Exported")
            } catch (e: Exception) {
                _message.tryEmit("Export failed: ${e.message}")
            }
        }
    }

    /** Importa linkuri de produs dintr-un CSV/text (orice coloana). Datele se completeaza la prima verificare. */
    fun importLinks(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = getApplication<Application>().contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("Cannot open file")

                val existing = repo.getAllProducts().map { repo.normalizeUrl(it.url) }.toSet()
                val urls = Regex("""https?://[^\s,;"]+""").findAll(text)
                    .map { it.value }
                    .distinctBy { repo.normalizeUrl(it) }
                    .filter { repo.normalizeUrl(it) !in existing }
                    .toList()

                urls.forEach { url ->
                    val id = repo.addProduct(url)
                    scheduleProductWorker(productId = id, delayMillis = 0L)
                }

                _message.tryEmit(
                    if (urls.isEmpty()) "No new links found" else "Imported ${urls.size} products"
                )
            } catch (e: Exception) {
                _message.tryEmit("Import failed: ${e.message}")
            }
        }
    }

    fun updateInterval(id: Long, hours: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.updateInterval(id, hours)

            val product = repo.getProductById(id) ?: return@launch
            val now = System.currentTimeMillis()
            val intervalMs = hours * 60L * 60L * 1000L

            val due = product.lastChecked <= 0L ||
                    product.lastChecked + intervalMs <= now

            if (due) {
                scheduleProductWorker(
                    productId = id,
                    delayMillis = 0L
                )
                _message.tryEmit("Interval set to ${hours}h • checking now")
            } else {
                val delayMillis = (product.lastChecked + intervalMs) - now
                scheduleProductWorker(
                    productId = id,
                    delayMillis = delayMillis
                )
                _message.tryEmit("Interval set to ${hours}h")
            }
        }
    }

    fun checkNow(productId: Long) {
        scheduleProductWorker(
            productId = productId,
            delayMillis = 0L
        )
        _message.tryEmit("Checking now…")
    }

    fun checkNowAll() {
        viewModelScope.launch(Dispatchers.IO) {
            repo.getAllProducts().forEach { product ->
                scheduleProductWorker(
                    productId = product.id,
                    delayMillis = 0L
                )
            }

            _message.tryEmit("Checking all products…")
        }
    }

    private fun scheduleProductWorker(
        productId: Long,
        delayMillis: Long
    ) {
        val request = OneTimeWorkRequestBuilder<PriceCheckWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    PriceCheckWorker.KEY_PRODUCT_ID to productId
                )
            )
            .build()

        WorkManager.getInstance(getApplication())
            .enqueueUniqueWork(
                productWorkName(productId),
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    private fun scheduleCompareWorker(
        productId: Long,
        delayMillis: Long
    ) {
        val request = OneTimeWorkRequestBuilder<CompareCheckWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    CompareCheckWorker.KEY_PRODUCT_ID to productId
                )
            )
            .build()

        WorkManager.getInstance(getApplication())
            .enqueueUniqueWork(
                compareWorkName(productId),
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    private fun productWorkName(id: Long): String {
        return "pricepulse_product_check_$id"
    }

    private fun compareWorkName(id: Long): String {
        return "pricepulse_compare_check_$id"
    }

    private fun sortProducts(
        products: List<UiProduct>,
        sortType: SortType,
        now: Long
    ): List<UiProduct> {
        return when (sortType) {
            SortType.RECENTLY_ADDED -> {
                products.sortedByDescending { it.id }
            }

            SortType.NEXT_CHECK -> {
                products.sortedBy {
                    remainingMillis(
                        lastChecked = it.lastChecked,
                        intervalHours = it.checkIntervalHours,
                        now = now
                    )
                }
            }

            SortType.LATEST_CHECK -> {
                products.sortedByDescending { it.lastChecked }
            }

            SortType.BIGGEST_DROP -> {
                products.sortedByDescending {
                    extractSignedPercent(it.priceChangeText, expectDrop = true)
                }
            }

            SortType.BIGGEST_INCREASE -> {
                products.sortedByDescending {
                    extractSignedPercent(it.priceChangeText, expectDrop = false)
                }
            }
        }
    }

    private fun buildPriceChange(
        oldPrice: Long?,
        newPrice: Long?
    ): Pair<String, Boolean>? {
        if (oldPrice == null || newPrice == null) return null
        if (oldPrice == newPrice) return null
        if (oldPrice <= 0L) return null

        val diff = newPrice - oldPrice
        val percent = (abs(diff).toDouble() / oldPrice.toDouble()) * 100.0
        val text = String.format("%.0f%%", percent)

        return if (diff < 0L) {
            "↓$text" to true
        } else {
            "↑$text" to false
        }
    }

    private fun buildCountdownText(
        lastChecked: Long,
        intervalHours: Int,
        now: Long
    ): String {
        if (lastChecked <= 0L) return "Check due now"

        val remaining = remainingMillis(lastChecked, intervalHours, now)
        if (remaining <= 0L) return "Check due now"

        val totalSeconds = remaining / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        return String.format("%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun buildCompareCountdownText(
        compareLastChecked: Long,
        intervalHours: Int,
        now: Long,
        compareEnabled: Boolean
    ): String? {
        if (!compareEnabled) return null

        if (compareLastChecked == 0L) {
            return "Compare starts in 00:01:00"
        }

        val nextCheckAt = compareLastChecked + intervalHours * 3600000L
        val remaining = nextCheckAt - now

        if (remaining <= 0L) return "Compare due now"

        val totalSeconds = remaining / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        return String.format(
            "Next compare in %02d:%02d:%02d",
            hours,
            minutes,
            seconds
        )
    }

    private fun remainingMillis(
        lastChecked: Long,
        intervalHours: Int,
        now: Long
    ): Long {
        val nextCheckAt = lastChecked + intervalHours * 3600000L
        return nextCheckAt - now
    }

    private fun extractSignedPercent(
        text: String?,
        expectDrop: Boolean
    ): Int {
        if (text == null) return Int.MIN_VALUE

        val isDrop = text.startsWith("↓")
        val isIncrease = text.startsWith("↑")

        if (expectDrop && !isDrop) return Int.MIN_VALUE
        if (!expectDrop && !isIncrease) return Int.MIN_VALUE

        return text
            .drop(1)
            .removeSuffix("%")
            .toIntOrNull()
            ?: Int.MIN_VALUE
    }

    private fun hasComparableIdentity(
        sku: String?,
        ean: String?,
        mpn: String?,
        brand: String?,
        model: String?
    ): Boolean {
        val hasSku = !sku.isNullOrBlank()
        val hasEan = !ean.isNullOrBlank()
        val hasMpn = !mpn.isNullOrBlank()
        val hasBrandAndModel = !brand.isNullOrBlank() && !model.isNullOrBlank()

        return hasSku || hasEan || hasMpn || hasBrandAndModel
    }

    private fun formatPrice(
        price: Long,
        currency: String
    ): String {
        return String.format("%.2f %s", price / 100.0, currency)
    }

    private fun normalizeUrlForCompare(url: String): String = repo.normalizeUrl(url)

    companion object {
        private const val FIRST_COMPARE_DELAY_MILLIS = 60_000L
    }
}

enum class SortType {
    RECENTLY_ADDED,
    NEXT_CHECK,
    LATEST_CHECK,
    BIGGEST_DROP,
    BIGGEST_INCREASE
}