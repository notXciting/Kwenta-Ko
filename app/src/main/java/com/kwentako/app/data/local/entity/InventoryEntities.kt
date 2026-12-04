package com.kwentako.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * A product the store sells, e.g. "Dinorado Rice".
 *
 * @property currentStock stock in [baseUnit] (e.g. kg). May go negative if the owner sells
 *   before recording a purchase; the app warns but does not block.
 * @property averageCost weighted average cost in **centavos per base unit**.
 */
@Entity(tableName = "items", indices = [Index("name")])
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val category: String? = null,
    val baseUnit: String,
    val currentStock: Double = 0.0,
    val averageCost: Double = 0.0,
    val lowStockThreshold: Double = 0.0,
    val notes: String? = null,
    val isArchived: Boolean = false,
    val createdAt: Long,
)

/**
 * A unit an item is bought or sold in, e.g. "Sack 50kg" with [conversionToBaseUnit] = 50.
 * Prices are in centavos per one of this unit.
 */
@Entity(
    tableName = "item_units",
    foreignKeys = [ForeignKey(entity = Item::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId")],
)
data class ItemUnit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val unitName: String,
    val conversionToBaseUnit: Double,
    val defaultBuyPrice: Long = 0,
    val defaultSellPrice: Long = 0,
    val isArchived: Boolean = false,
)

/** A manual stock correction. [quantityChange] is in the item's base unit (negative = removed). */
@Entity(
    tableName = "stock_adjustments",
    foreignKeys = [ForeignKey(entity = Item::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("itemId")],
)
data class StockAdjustment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val quantityChange: Double,
    val reason: AdjustmentReason,
    val date: LocalDate,
    val note: String? = null,
    val createdAt: Long,
)

/**
 * Append-only stock ledger. The sum of [change] for an item always equals [Item.currentStock];
 * this is what lets edits and deletes be audited.
 */
@Entity(
    tableName = "stock_movements",
    foreignKeys = [ForeignKey(entity = Item::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("itemId"), Index(value = ["source", "sourceId"])],
)
data class StockMovement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val change: Double,
    val source: MovementSource,
    val sourceId: Long,
    val date: LocalDate,
    val createdAt: Long,
)
