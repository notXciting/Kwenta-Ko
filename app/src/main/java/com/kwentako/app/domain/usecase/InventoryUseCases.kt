package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.StockDao
import com.kwentako.app.data.local.entity.AdjustmentReason
import com.kwentako.app.data.local.entity.Item
import com.kwentako.app.data.local.entity.ItemUnit
import com.kwentako.app.data.local.entity.MovementSource
import com.kwentako.app.data.local.entity.StockAdjustment
import com.kwentako.app.domain.logic.StockValue
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Quantity
import java.time.LocalDate
import javax.inject.Inject

/** A selling/buying unit on the item form. [id] is null for a new unit. Prices in centavos. */
data class UnitInput(
    val id: Long? = null,
    val unitName: String,
    val conversionToBaseUnit: Double,
    val defaultBuyPrice: Long = 0,
    val defaultSellPrice: Long = 0,
)

data class ItemInput(
    val name: String,
    val baseUnit: String,
    val units: List<UnitInput>,
    val category: String? = null,
    val lowStockThreshold: Double = 0.0,
    val notes: String? = null,
)

/** Creates and edits items and their units. Items with history are archived, never deleted. */
class SaveItemUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val itemDao: ItemDao,
    private val stockDao: StockDao,
    private val stock: StockLedger,
    private val clock: AppClock,
) {
    /**
     * Creates an item with its units. Optional [openingStock] (base units) is recorded as a
     * COUNT_CORRECTION adjustment valued at [openingCostPerBaseUnit] centavos.
     */
    suspend fun create(
        input: ItemInput,
        openingStock: Double = 0.0,
        openingCostPerBaseUnit: Double = 0.0,
        date: LocalDate = clock.today(),
    ): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val errors = validate(input, excludeId = 0)
        if (openingStock < 0) errors += ValidationError.MustNotBeNegative(Field.QUANTITY)
        if (openingCostPerBaseUnit < 0) errors += ValidationError.MustNotBeNegative(Field.PRICE)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)

        val itemId = itemDao.insert(
            Item(
                name = input.name.trim(), category = input.category?.trim()?.ifEmpty { null }, baseUnit = input.baseUnit.trim(),
                lowStockThreshold = input.lowStockThreshold, notes = input.notes?.trim()?.ifEmpty { null }, createdAt = clock.nowMillis(),
            )
        )
        input.units.forEach { itemDao.insertUnit(it.toEntity(itemId)) }
        if (openingStock > 0) {
            val adjId = stockDao.insertAdjustment(
                StockAdjustment(itemId = itemId, quantityChange = openingStock, reason = AdjustmentReason.COUNT_CORRECTION, date = date, createdAt = clock.nowMillis())
            )
            stock.change(itemId, openingStock, MovementSource.ADJUSTMENT, adjId, date) {
                StockValue(Quantity.round(openingStock), openingCostPerBaseUnit)
            }
        }
        SaveResult.Success(itemId)
    }

    /** Updates item details and units. Units left out of [ItemInput.units] are archived (history keeps them). */
    suspend fun update(itemId: Long, input: ItemInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val item = itemDao.getById(itemId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val errors = validate(input, excludeId = itemId)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)
        itemDao.update(
            item.copy(
                name = input.name.trim(), category = input.category?.trim()?.ifEmpty { null }, baseUnit = input.baseUnit.trim(),
                lowStockThreshold = input.lowStockThreshold, notes = input.notes?.trim()?.ifEmpty { null },
            )
        )
        val existing = itemDao.getUnits(itemId)
        val keptIds = input.units.mapNotNull { it.id }.toSet()
        existing.filter { it.id !in keptIds && !it.isArchived }.forEach { itemDao.updateUnit(it.copy(isArchived = true)) }
        input.units.forEach { u ->
            if (u.id == null) itemDao.insertUnit(u.toEntity(itemId))
            else itemDao.updateUnit(u.toEntity(itemId).copy(id = u.id))
        }
        SaveResult.Success(itemId)
    }

    suspend fun setArchived(itemId: Long, archived: Boolean) {
        tx.run { itemDao.getById(itemId)?.let { itemDao.update(it.copy(isArchived = archived)) } }
    }

    private suspend fun validate(input: ItemInput, excludeId: Long): MutableList<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        if (input.name.isBlank()) errors += ValidationError.Required(Field.NAME)
        else if (itemDao.countByName(input.name.trim(), excludeId) > 0) errors += ValidationError.DuplicateName(0, false)
        if (input.baseUnit.isBlank()) errors += ValidationError.Required(Field.BASE_UNIT)
        if (input.lowStockThreshold < 0) errors += ValidationError.MustNotBeNegative(Field.THRESHOLD)
        if (input.units.isEmpty()) errors += ValidationError.Required(Field.UNIT)
        input.units.forEach { u ->
            if (u.unitName.isBlank()) errors += ValidationError.Required(Field.UNIT)
            if (u.conversionToBaseUnit <= 0) errors += ValidationError.MustBePositive(Field.CONVERSION)
            if (u.defaultBuyPrice < 0 || u.defaultSellPrice < 0) errors += ValidationError.MustNotBeNegative(Field.PRICE)
        }
        return errors
    }

    private fun UnitInput.toEntity(itemId: Long) = ItemUnit(
        itemId = itemId, unitName = unitName.trim(), conversionToBaseUnit = conversionToBaseUnit,
        defaultBuyPrice = defaultBuyPrice, defaultSellPrice = defaultSellPrice,
    )
}

/** Manual stock corrections (damaged, spilled, recount). Average cost is unchanged. */
class AdjustStockUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val itemDao: ItemDao,
    private val stockDao: StockDao,
    private val stock: StockLedger,
    private val clock: AppClock,
) {
    /**
     * Changes stock by [quantityChange] base units (negative removes). Warns if stock goes below zero.
     */
    suspend operator fun invoke(
        itemId: Long,
        quantityChange: Double,
        reason: AdjustmentReason,
        date: LocalDate,
        note: String? = null,
    ): SaveResult<Long> = tx.run<SaveResult<Long>> {
        if (quantityChange == 0.0) return@run SaveResult.Invalid(ValidationError.Required(Field.QUANTITY_CHANGE))
        itemDao.getById(itemId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val warnings = if (quantityChange < 0) stock.negativeStockWarnings(mapOf(itemId to -quantityChange)) else emptyList()
        val adjId = stockDao.insertAdjustment(
            StockAdjustment(
                itemId = itemId, quantityChange = Quantity.round(quantityChange), reason = reason, date = date,
                note = note?.trim()?.ifEmpty { null }, createdAt = clock.nowMillis(),
            )
        )
        stock.change(itemId, Quantity.round(quantityChange), MovementSource.ADJUSTMENT, adjId, date)
        SaveResult.Success(adjId, warnings)
    }
}
