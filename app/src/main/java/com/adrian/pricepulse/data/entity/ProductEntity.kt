package com.adrian.pricepulse.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["url"], unique = true)
    ]
)
data class ProductEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    val url: String,

    val title: String = "Sample Product",

    val imageUrl: String? = null,

    // price stored in bani (ex: 19900 = 199.00 RON)
    val currentPrice: Long? = null,
    val previousPrice: Long? = null,
    val currency: String = "RON",

    val inStock: Boolean = true,

    // product identity (used for compare)
    val sku: String? = null,
    val ean: String? = null,
    val mpn: String? = null,
    val brand: String? = null,
    val model: String? = null,

    // user settings
    val notifyDropPercent: Int = 10,
    // alerta cand pretul ajunge sub aceasta valoare (bani); null = dezactivat
    val targetPrice: Long? = null,
    // cel mai mic pret observat (bani)
    val lowestPrice: Long? = null,
    // grup / lista definita de utilizator
    val groupName: String? = null,
    val checkIntervalHours: Int = 6,

    // main price-check timestamp
    val lastChecked: Long = 0L,

    // compare feature
    val compareEnabled: Boolean = false,
    val hasCompareResults: Boolean = false,
    val compareLastChecked: Long = 0L,
    val compareIntervalHours: Int = 12
)