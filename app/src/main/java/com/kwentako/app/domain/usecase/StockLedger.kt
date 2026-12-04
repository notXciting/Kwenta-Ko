package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.StockDao
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.MovementSource
import com.kwentako.app.data.local.entity.StockMovement
import com.kwentako.app.domain.logic.StockValue
import com.kwentako.app.domain.logic.WeightedAverageCost
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.SaveWarning
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Money
import com.kwentako.app.util.Quantity
import java.time.LocalDate
import javax.inject.Inject

/** A line typed on the New Sale / New Purchase screen. [price] is per unit, in centavos. */
data class LineInput(val itemId: Long, val unitId: Long, val quantity: Double, val price: Long)

/** A [LineInput] with its item and unit loaded and totals computed. */
data class ResolvedLine(val item: Item, val unit: ItemUnit, val quantity: Double, val price: Long) {
    val baseQuantity: Double get() = Quantity.round(quantity * unit.conversionToBaseUnit)
    val lineTotal: Long get() = Money.round(quantity * price)
}

/**
 * The only place that changes item stock. Every change writes a [StockMovement] so the ledger
 * always sums to [Item.currentStock]. Callers must already be inside a transaction.
 */
class StockLedger @Inject constructor(
    private val itemDao: ItemDao,
    private val stockDao: StockDao,
    private val clock: AppClock,
) {
    /**
     * Changes stock of [itemId] by [quantity] base units and records the movement.
     * [revalue] computes the new stock/average; the default keeps the average cost.
     */
    suspend fun change(
        itemId: Long,
        quantity: Double,
        source: MovementSource,
        sourceId: Long,
        date: LocalDate,
        revalue: (StockValue) -> StockValue = { it.copy(stock = Quantity.round(it.stock + quantity)) },
    ): Item {
        val item = requireNotNull(itemDao.getById(itemId)) { "Item $itemId not found" }
        val next = revalue(StockValue(item.currentStock, item.averageCost))
        itemDao.updateStockAndCost(itemId, next.stock, next.averageCost)
        stockDao.insertMovement(
            StockMovement(itemId = itemId, change = quantity, source = source, sourceId = sourceId, date = date, createdAt = clock.nowMillis())
        )
        return item.copy(currentStock = next.stock, averageCost = next.averageCost)
    }

    /** Adds [value] centavos (may be negative) to the item's stock value without moving quantity. */
    suspend fun revalue(itemId: Long, value: Long) {
        val item = itemDao.getById(itemId) ?: return
        val next = WeightedAverageCost.addValue(StockValue(item.currentStock, item.averageCost), value)
        itemDao.updateStockAndCost(itemId, next.stock, next.averageCost)
    }

    /**
     * Warnings for items that would end below zero after taking out [outgoing] and putting back
     * [incoming] (both maps of itemId → base quantity).
     */
    suspend fun negativeStockWarnings(outgoing: Map<Long, Double>, incoming: Map<Long, Double> = emptyMap()): List<SaveWarning> =
        outgoing.mapNotNull { (itemId, out) ->
            val item = itemDao.getById(itemId) ?: return@mapNotNull null
            val result = Quantity.round(item.currentStock + (incoming[itemId] ?: 0.0) - out)
            if (result < 0) SaveWarning.NegativeStock(itemId, item.name, result) else null
        }

    /** Loads items/units for [inputs], adding validation errors for anything invalid. */
    suspend fun resolveLines(inputs: List<LineInput>, errors: MutableList<ValidationError>): List<ResolvedLine> {
        if (inputs.isEmpty()) {
            errors += ValidationError.Required(Field.LINES)
            return emptyList()
        }
        val resolved = inputs.mapNotNull { input ->
            if (input.quantity <= 0) errors += ValidationError.MustBePositive(Field.QUANTITY)
            if (input.price < 0) errors += ValidationError.MustNotBeNegative(Field.PRICE)
            val item = itemDao.getById(input.itemId)
            val unit = itemDao.getUnit(input.unitId)
            when {
                item == null || unit == null -> { errors += ValidationError.NotFound; null }
                unit.itemId != item.id -> { errors += ValidationError.UnitDoesNotMatchItem; null }
                else -> ResolvedLine(item, unit, input.quantity, input.price)
            }
        }
        return if (errors.isEmpty()) resolved else emptyList()
    }
}

internal fun List<ResolvedLine>.baseQuantityByItem(): Map<Long, Double> =
    groupBy { it.item.id }.mapValues { (_, lines) -> lines.sumOf { it.baseQuantity } }

/** Warnings of a successful result (empty for failures). */
val SaveResult<*>.warnings: List<SaveWarning> get() = (this as? SaveResult.Success)?.warnings.orEmpty()
