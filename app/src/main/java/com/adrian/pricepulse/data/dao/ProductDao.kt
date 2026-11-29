package com.adrian.pricepulse.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.adrian.pricepulse.data.entity.CompareResultEntity
import com.adrian.pricepulse.data.entity.PriceHistoryEntity
import com.adrian.pricepulse.data.entity.ProductEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProductDao {

    // =========================
    // 🔹 PRODUCTS
    // =========================

    @Query("SELECT * FROM products ORDER BY id DESC")
    fun observeProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductById(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): ProductEntity?

    @Query("SELECT * FROM products")
    suspend fun getAllProducts(): List<ProductEntity>

    // IGNORE (nu REPLACE): REPLACE ar sterge randul si ar schimba id-ul, lasand istoric orfan.
    // Returneaza -1 daca url-ul exista deja.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProduct(product: ProductEntity): Long

    @Update
    suspend fun updateProduct(product: ProductEntity): Int

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteProductById(id: Long)

    // =========================
    // 🔹 PRICE HISTORY
    // =========================

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: PriceHistoryEntity): Long

    @Query("""
        SELECT * FROM price_history 
        WHERE productId = :productId 
        ORDER BY timestamp DESC
    """)
    suspend fun getFullHistory(productId: Long): List<PriceHistoryEntity>

    @Query("""
        SELECT * FROM price_history
        WHERE productId = :productId
        ORDER BY timestamp DESC
        LIMIT 1
    """)
    suspend fun getLastHistory(productId: Long): PriceHistoryEntity?

    @Query("""
        SELECT * FROM price_history
        WHERE productId = :productId AND timestamp >= :since
        ORDER BY timestamp DESC
    """)
    suspend fun getHistorySince(productId: Long, since: Long): List<PriceHistoryEntity>

    @Query("SELECT * FROM price_history ORDER BY productId, timestamp")
    suspend fun getAllHistory(): List<PriceHistoryEntity>

    @Query("DELETE FROM price_history WHERE productId = :productId")
    suspend fun deleteHistoryForProduct(productId: Long)

    // =========================
    // 🔹 COMPARE RESULTS
    // =========================

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCompareResults(results: List<CompareResultEntity>)

    @Query("""
        SELECT * FROM compare_results
        WHERE productId = :productId
        ORDER BY price ASC
    """)
    fun observeCompareResults(productId: Long): Flow<List<CompareResultEntity>>

    @Query("""
        SELECT * FROM compare_results
        WHERE productId = :productId
        ORDER BY price ASC
    """)
    suspend fun getCompareResults(productId: Long): List<CompareResultEntity>

    @Query("DELETE FROM compare_results WHERE productId = :productId")
    suspend fun deleteCompareResults(productId: Long)

    // =========================
    // 🔹 DUE PRODUCTS (existing logic)
    // =========================

    // Produs scadent = niciodata verificat sau intervalul propriu a expirat.
    @Query("""
        SELECT * FROM products
        WHERE lastChecked = 0
        OR lastChecked + (checkIntervalHours * 3600000) <= :now
    """)
    suspend fun getDueProducts(now: Long): List<ProductEntity>
}