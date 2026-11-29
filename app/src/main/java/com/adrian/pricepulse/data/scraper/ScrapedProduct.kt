package com.adrian.pricepulse.data.scraper

data class ScrapedProduct(
    val title: String?,
    val imageUrl: String?,
    val priceValue: Double?,
    val currency: String?,
    val inStock: Boolean?,

    // identity fields used for compare
    val sku: String? = null,
    val ean: String? = null,
    val mpn: String? = null,
    val brand: String? = null,
    val model: String? = null
)