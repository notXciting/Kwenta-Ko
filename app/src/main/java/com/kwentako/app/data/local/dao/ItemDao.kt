package com.kwentako.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.StockAdjustment
import com.kwentako.app.data.local.entity.StockMovement
import com.kwentako.app.data.local.relation.ItemWithUnits
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Insert suspend fun insert(item: Item): Long
    @Update suspend fun update(item: Item)

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getById(id: Long): Item?

    @Query("SELECT * FROM items WHERE id = :id")
    fun observe(id: Long): Flow<Item?>

    @Transaction
    @Query("SELECT * FROM items WHERE id = :id")
    fun observeWithUnits(id: Long): Flow<ItemWithUnits?>

    @Transaction
    @Query("SELECT * FROM items WHERE isArchived = 0 AND name LIKE '%' || :query || '%' ORDER BY name")
    fun observeActiveWithUnits(query: String = ""): Flow<List<ItemWithUnits>>

    @Query("SELECT * FROM items WHERE isArchived = 0 AND lowStockThreshold > 0 AND currentStock <= lowStockThreshold ORDER BY name")
    fun observeLowStock(): Flow<List<Item>>

    @Query("SELECT * FROM items WHERE isArchived = 0 AND lowStockThreshold > 0 AND currentStock <= lowStockThreshold ORDER BY name")
    suspend fun getLowStock(): List<Item>

    @Query("UPDATE items SET currentStock = :stock, averageCost = :averageCost WHERE id = :id")
    suspend fun updateStockAndCost(id: Long, stock: Double, averageCost: Double)

    @Query("SELECT COUNT(*) FROM items WHERE name = :name COLLATE NOCASE AND id != :excludeId")
    suspend fun countByName(name: String, excludeId: Long = 0): Int

    @Insert suspend fun insertUnit(unit: ItemUnit): Long
    @Update suspend fun updateUnit(unit: ItemUnit)

    @Query("SELECT * FROM item_units WHERE id = :id")
    suspend fun getUnit(id: Long): ItemUnit?

    @Query("SELECT * FROM item_units WHERE itemId = :itemId ORDER BY conversionToBaseUnit DESC")
    suspend fun getUnits(itemId: Long): List<ItemUnit>
}

@Dao
interface StockDao {
    @Insert suspend fun insertMovement(movement: StockMovement): Long
    @Insert suspend fun insertAdjustment(adjustment: StockAdjustment): Long

    @Query("SELECT * FROM stock_movements WHERE itemId = :itemId ORDER BY date DESC, id DESC")
    fun observeMovements(itemId: Long): Flow<List<StockMovement>>

    @Query("SELECT * FROM stock_movements WHERE itemId = :itemId ORDER BY id")
    suspend fun getMovements(itemId: Long): List<StockMovement>

    @Query("SELECT COALESCE(SUM(change), 0) FROM stock_movements WHERE itemId = :itemId")
    suspend fun sumMovements(itemId: Long): Double

    @Query("SELECT * FROM stock_adjustments WHERE itemId = :itemId ORDER BY date DESC, id DESC")
    fun observeAdjustments(itemId: Long): Flow<List<StockAdjustment>>
}
