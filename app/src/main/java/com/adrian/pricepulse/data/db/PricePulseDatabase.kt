package com.adrian.pricepulse.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.adrian.pricepulse.data.dao.ProductDao
import com.adrian.pricepulse.data.entity.CompareResultEntity
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import com.adrian.pricepulse.data.entity.ProductEntity

@Database(
    entities = [
        ProductEntity::class,
        PriceHistoryEntity::class,
        CompareResultEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class PricePulseDatabase : RoomDatabase() {

    abstract fun productDao(): ProductDao

    companion object {

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN targetPrice INTEGER")
                db.execSQL("ALTER TABLE products ADD COLUMN lowestPrice INTEGER")
                db.execSQL("ALTER TABLE products ADD COLUMN groupName TEXT")
                db.execSQL(
                    """
                    UPDATE products SET lowestPrice =
                        (SELECT MIN(price) FROM price_history WHERE productId = products.id)
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: PricePulseDatabase? = null

        fun get(context: Context): PricePulseDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PricePulseDatabase::class.java,
                    "pricepulse.db"
                )
                    // Doar schemele vechi (1,2) pot fi resetate. De la v3 in sus sunt necesare Migration-uri
                    // reale, altfel se pierde istoricul de preturi.
                    .addMigrations(MIGRATION_3_4)
                    .fallbackToDestructiveMigrationFrom(1, 2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}