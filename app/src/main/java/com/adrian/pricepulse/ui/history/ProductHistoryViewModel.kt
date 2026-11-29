package com.adrian.pricepulse.ui.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adrian.pricepulse.data.db.PricePulseDatabase
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import com.adrian.pricepulse.data.entity.ProductEntity
import com.adrian.pricepulse.data.repo.ProductRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProductHistoryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = ProductRepository(
        PricePulseDatabase.get(app).productDao()
    )

    private val _product = MutableStateFlow<ProductEntity?>(null)
    val product: StateFlow<ProductEntity?> = _product.asStateFlow()

    private val _history = MutableStateFlow<List<PriceHistoryEntity>>(emptyList())
    val history: StateFlow<List<PriceHistoryEntity>> = _history.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun load(productId: Long) {
        if (productId <= 0L) {
            _product.value = null
            _history.value = emptyList()
            _error.value = "Invalid product"
            _isLoading.value = false
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null

            try {
                val productResult = withContext(Dispatchers.IO) {
                    repo.getProductById(productId)
                }

                if (productResult == null) {
                    _product.value = null
                    _history.value = emptyList()
                    _error.value = "Product not found"
                    return@launch
                }

                val historyResult = withContext(Dispatchers.IO) {
                    repo.getFullHistory(productId)
                }

                _product.value = productResult
                _history.value = historyResult
            } catch (e: Exception) {
                _product.value = null
                _history.value = emptyList()
                _error.value = e.message ?: "Could not load product history"
            } finally {
                _isLoading.value = false
            }
        }
    }
}