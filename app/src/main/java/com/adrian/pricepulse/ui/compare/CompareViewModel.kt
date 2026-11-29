package com.adrian.pricepulse.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.adrian.pricepulse.data.dao.ProductDao
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class CompareViewModel(
    productId: Long,
    dao: ProductDao
) : ViewModel() {

    val results: StateFlow<List<CompareUiResult>> =
        dao.observeCompareResults(productId)
            .map { entities ->
                entities.map { entity ->
                    CompareUiResult(
                        id = entity.id,
                        storeName = entity.storeName,
                        title = entity.title,
                        url = entity.url,
                        imageUrl = entity.imageUrl,
                        priceText = formatPrice(
                            price = entity.price,
                            currency = entity.currency
                        )
                    )
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val productTitle: StateFlow<String?> =
        dao.observeProducts()
            .map { products ->
                products.firstOrNull { it.id == productId }?.title
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null
            )

    private fun formatPrice(
        price: Long?,
        currency: String
    ): String {
        if (price == null) return "N/A"
        return String.format("%.2f %s", price / 100.0, currency)
    }
}

data class CompareUiResult(
    val id: Long,
    val storeName: String,
    val title: String?,
    val url: String,
    val imageUrl: String?,
    val priceText: String
)