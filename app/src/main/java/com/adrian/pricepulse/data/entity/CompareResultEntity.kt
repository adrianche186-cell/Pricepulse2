package com.adrian.pricepulse.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "compare_results",
    indices = [
        Index(value = ["productId"]),
        Index(value = ["url"]),
        Index(value = ["storeName"])
    ]
)
data class CompareResultEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    // referinta catre produsul principal
    val productId: Long,

    // magazin (eMAG, Altex, PC Garage etc)
    val storeName: String,

    val title: String?,

    val url: String,

    val imageUrl: String?,

    // pret in bani (ex: 1749899 = 17498.99)
    val price: Long?,

    val currency: String = "RON",

    // pentru debugging / matching
    val matchedSku: String? = null,
    val matchedEan: String? = null,
    val matchedMpn: String? = null,
    val matchedBrand: String? = null,
    val matchedModel: String? = null,

    // cand a fost verificat acest rezultat
    val lastChecked: Long
)