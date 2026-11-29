package com.adrian.pricepulse.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "price_history",
    indices = [Index(value = ["productId", "timestamp"])]
)
data class PriceHistoryEntity(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    val productId: Long,

    val price: Long, // bani

    val currency: String = "RON",

    val timestamp: Long = System.currentTimeMillis()
)