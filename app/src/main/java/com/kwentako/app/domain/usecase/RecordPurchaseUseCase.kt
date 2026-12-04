package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SupplierDao
import com.kwentako.app.data.local.entity.MovementSource
import com.kwentako.app.data.local.entity.Payment
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.data.local.entity.Purchase
import com.kwentako.app.data.local.entity.PurchaseLine
import com.kwentako.app.domain.logic.PaymentStatusCalculator
import com.kwentako.app.domain.logic.WeightedAverageCost
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Quantity
import java.time.LocalDate
import javax.inject.Inject

/** Everything on the New Purchase screen except "amount paid now". Line price = cost per unit. */
data class PurchaseInput(
    val supplierId: Long,
    val date: LocalDate,
    val lines: List<LineInput>,
    val dueDate: LocalDate? = null,
    val notes: String? = null,
)

/**
 * Creates, edits, deletes and restores purchases. Each purchase increases stock and updates the
 * items' weighted average cost; reversing it removes exactly the same quantity and value.
 */
class RecordPurchaseUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val purchaseDao: PurchaseDao,
    private val supplierDao: SupplierDao,
    private val paymentDao: PaymentDao,
    private val stock: StockLedger,
    private val transport: ApplyTransportCostUseCase,
    private val clock: AppClock,
) {
    /**
     * Records a purchase: adds quantity × unit conversion to each item's stock, updates weighted
     * average cost, and records [amountPaidNow] as a payment. Status PAID / PARTIAL / UNPAID.
     */
    suspend fun create(input: PurchaseInput, amountPaidNow: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val errors = validateHeader(input)
        if (amountPaidNow < 0) errors += ValidationError.MustNotBeNegative(Field.AMOUNT_PAID)
        val lines = stock.resolveLines(input.lines, errors)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)

        val total = lines.sumOf { it.lineTotal }
        if (amountPaidNow > total) return@run SaveResult.Invalid(ValidationError.Overpayment(total))

        val now = clock.nowMillis()
        val purchaseId = purchaseDao.insert(
            Purchase(
                supplierId = input.supplierId, date = input.date, totalAmount = total, amountPaid = amountPaidNow,
                status = PaymentStatusCalculator.forPurchase(total, amountPaidNow), dueDate = input.dueDate,
                notes = input.notes?.trim(), createdAt = now,
            )
        )
        receive(purchaseId, lines, input.date)
        if (amountPaidNow > 0) {
            paymentDao.insert(
                Payment(
                    type = PaymentType.PAID_TO_SUPPLIER, referenceId = purchaseId, partyId = input.supplierId,
                    amount = amountPaidNow, date = input.date, createdAt = now,
                )
            )
        }
        SaveResult.Success(purchaseId)
    }

    /**
     * Edits a purchase: reverses the old lines (quantity, value and any allocated transport cost),
     * applies the new lines, then re-allocates linked transport cost.
     */
    suspend fun edit(purchaseId: Long, input: PurchaseInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val purchase = purchaseDao.getById(purchaseId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val errors = validateHeader(input)
        val lines = stock.resolveLines(input.lines, errors)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)

        val total = lines.sumOf { it.lineTotal }
        val paid = paymentDao.sumForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId)
        if (paid > total) return@run SaveResult.Invalid(ValidationError.PaymentsExceedTotal(paid, total))

        val oldLines = purchaseDao.getLines(purchaseId)
        val warnings = stock.negativeStockWarnings(oldLines.baseByItem(), lines.baseQuantityByItem())
        reverse(purchaseId, oldLines, input.date, MovementSource.EDIT)
        purchaseDao.deleteLines(purchaseId)
        receive(purchaseId, lines, input.date)
        purchaseDao.update(
            purchase.copy(
                supplierId = input.supplierId, date = input.date, totalAmount = total, amountPaid = paid,
                status = PaymentStatusCalculator.forPurchase(total, paid), dueDate = input.dueDate,
                notes = input.notes?.trim(), allocatedTransportCost = 0,
            )
        )
        paymentDao.updatePartyForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId, input.supplierId)
        transport.reapply(purchaseId)
        SaveResult.Success(purchaseId, warnings)
    }

    /** Soft-deletes a purchase and its payments and removes its stock (warns if stock goes negative). */
    suspend fun delete(purchaseId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val purchase = purchaseDao.getById(purchaseId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val ts = clock.nowMillis()
        val lines = purchaseDao.getLines(purchaseId)
        val warnings = stock.negativeStockWarnings(lines.baseByItem())
        reverse(purchaseId, lines, clock.today(), MovementSource.DELETE)
        lines.filter { it.allocatedTransportCost != 0L }.forEach { purchaseDao.updateLine(it.copy(allocatedTransportCost = 0)) }
        paymentDao.softDeleteForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId, ts)
        purchaseDao.update(purchase.copy(deletedAt = ts, allocatedTransportCost = 0))
        SaveResult.Success(purchaseId, warnings)
    }

    /** Undoes [delete]. */
    suspend fun restore(purchaseId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val purchase = purchaseDao.getById(purchaseId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val ts = purchase.deletedAt ?: return@run SaveResult.Success(purchaseId)
        for (line in purchaseDao.getLines(purchaseId)) {
            val qty = line.baseQuantity()
            stock.change(line.itemId, qty, MovementSource.PURCHASE, purchaseId, purchase.date) {
                WeightedAverageCost.receive(it, qty, line.lineTotal)
            }
        }
        paymentDao.restoreForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId, ts)
        val paid = paymentDao.sumForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId)
        purchaseDao.update(
            purchase.copy(deletedAt = null, amountPaid = paid, status = PaymentStatusCalculator.forPurchase(purchase.totalAmount, paid))
        )
        transport.reapply(purchaseId)
        SaveResult.Success(purchaseId)
    }

    private suspend fun validateHeader(input: PurchaseInput): MutableList<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        if (supplierDao.getById(input.supplierId) == null) errors += ValidationError.Required(Field.SUPPLIER)
        return errors
    }

    private suspend fun receive(purchaseId: Long, lines: List<ResolvedLine>, date: LocalDate) {
        for (line in lines) {
            purchaseDao.insertLine(
                PurchaseLine(
                    purchaseId = purchaseId, itemId = line.item.id, unitId = line.unit.id, quantity = line.quantity,
                    unitCost = line.price, lineTotal = line.lineTotal, conversionToBaseUnit = line.unit.conversionToBaseUnit,
                )
            )
            stock.change(line.item.id, line.baseQuantity, MovementSource.PURCHASE, purchaseId, date) {
                WeightedAverageCost.receive(it, line.baseQuantity, line.lineTotal)
            }
        }
    }

    private suspend fun reverse(purchaseId: Long, lines: List<PurchaseLine>, date: LocalDate, source: MovementSource) {
        for (line in lines) {
            val qty = line.baseQuantity()
            stock.change(line.itemId, -qty, source, purchaseId, date) {
                WeightedAverageCost.reverseReceive(it, qty, line.lineTotal + line.allocatedTransportCost)
            }
        }
    }

    private fun PurchaseLine.baseQuantity() = Quantity.round(quantity * conversionToBaseUnit)
    private fun List<PurchaseLine>.baseByItem() = groupBy { it.itemId }.mapValues { (_, l) -> l.sumOf { it.baseQuantity() } }
}
