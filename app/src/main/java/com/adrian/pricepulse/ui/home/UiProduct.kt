package com.adrian.pricepulse.ui.home

data class UiProduct(
    val id: Long,
    val url: String,
    val title: String,
    val imageUrl: String?,

    val currentPrice: String,
    val oldPrice: String?,

    val checkIntervalHours: Int,
    val lastChecked: Long,
    val countdownText: String,

    val priceChangeText: String?,
    val priceDrop: Boolean?,

    val sku: String? = null,
    val ean: String? = null,
    val mpn: String? = null,
    val brand: String? = null,
    val model: String? = null,

    val hasComparableIdentity: Boolean = false,

    val compareEnabled: Boolean = false,
    val hasCompareResults: Boolean = false,
    val compareLastChecked: Long = 0L,
    val compareIntervalHours: Int = 12,
    val compareCountdownText: String? = null,

    val currentPriceRaw: Long? = null,
    val currency: String = "RON",
    val inStock: Boolean = true,
    val lowestEver: Boolean = false,
    val targetText: String? = null,
    val targetReached: Boolean = false,
    val targetInput: String = "",
    val notifyDropPercent: Int = 10,
    val groupName: String? = null
)