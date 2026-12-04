package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.CustomerDao
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.entity.MovementSource
import com.kwentako.app.data.local.entity.Payment
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.data.local.entity.Sale
import com.kwentako.app.data.local.entity.SaleLine
import com.kwentako.app.domain.logic.PaymentStatusCalculator
import com.kwentako.app.domain.logic.WeightedAverageCost
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import com.kwentako.app.util.Quantity
import java.time.LocalDate
import javax.inject.Inject

/** Everything on the New Sale screen except the "amount paid now" field. */
data class SaleInput(
    val customerId: Long?,
    val date: LocalDate,
    val lines: List<LineInput>,
    val deliveryFeeCharged: Long = 0,
    val dueDate: LocalDate? = null,
    val notes: String? = null,
)

/**
 * Creates, edits, deletes and restores sales. Every operation is one Room transaction that keeps
 * stock, the stock ledger, payments and the sale's cached paid amount/status consistent.
 */
class RecordSaleUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val saleDao: SaleDao,
    private val customerDao: CustomerDao,
    private val paymentDao: PaymentDao,
    private val stock: StockLedger,
    private val clock: AppClock,
) {
    /**
     * Records a new sale: decreases stock (warning, not blocking, if it goes negative), stores
     * cost of goods at the current weighted average cost, and records [amountPaidNow] as a payment.
     * Status is PAID, PARTIAL, or UTANG (nothing paid).
     */
    suspend fun create(input: SaleInput, amountPaidNow: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val errors = validateHeader(input)
        if (amountPaidNow < 0) errors += ValidationError.MustNotBeNegative(Field.AMOUNT_PAID)
        val lines = stock.resolveLines(input.lines, errors)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)

        val total = lines.sumOf { it.lineTotal } + input.deliveryFeeCharged
        if (amountPaidNow > total) return@run SaveResult.Invalid(ValidationError.Overpayment(total))

        val warnings = stock.negativeStockWarnings(lines.baseQuantityByItem())
        val now = clock.nowMillis()
        val saleId = saleDao.insert(
            Sale(
                customerId = input.customerId, date = input.date, totalAmount = total, amountPaid = amountPaidNow,
                status = PaymentStatusCalculator.forSale(total, amountPaidNow), dueDate = input.dueDate,
                deliveryFeeCharged = input.deliveryFeeCharged, notes = input.notes?.trim(), createdAt = now,
            )
        )
        takeOut(saleId, lines, input.date)
        if (amountPaidNow > 0) {
            paymentDao.insert(
                Payment(
                    type = PaymentType.RECEIVED_FROM_CUSTOMER, referenceId = saleId, partyId = input.customerId,
                    amount = amountPaidNow, date = input.date, createdAt = now,
                )
            )
        }
        SaveResult.Success(saleId, warnings)
    }

    /**
     * Edits a sale: puts the old lines back into stock, then applies the new ones. Existing payments
     * are kept; the edit is refused if they would exceed the new total.
     */
    suspend fun edit(saleId: Long, input: SaleInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val sale = saleDao.getById(saleId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val errors = validateHeader(input)
        val lines = stock.resolveLines(input.lines, errors)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)

        val total = lines.sumOf { it.lineTotal } + input.deliveryFeeCharged
        val paid = paymentDao.sumForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId)
        if (paid > total) return@run SaveResult.Invalid(ValidationError.PaymentsExceedTotal(paid, total))

        val oldLines = saleDao.getLines(saleId)
        val warnings = stock.negativeStockWarnings(lines.baseQuantityByItem(), oldLines.baseByItem())

        putBack(saleId, oldLines, input.date, MovementSource.EDIT)
        saleDao.deleteLines(saleId)
        takeOut(saleId, lines, input.date)
        saleDao.update(
            sale.copy(
                customerId = input.customerId, date = input.date, totalAmount = total, amountPaid = paid,
                status = PaymentStatusCalculator.forSale(total, paid), dueDate = input.dueDate,
                deliveryFeeCharged = input.deliveryFeeCharged, notes = input.notes?.trim(),
            )
        )
        paymentDao.updatePartyForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId, input.customerId)
        SaveResult.Success(saleId, warnings)
    }

    /** Soft-deletes a sale and its payments and returns its items to stock. Undo with [restore]. */
    suspend fun delete(saleId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val sale = saleDao.getById(saleId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val ts = clock.nowMillis()
        putBack(saleId, saleDao.getLines(saleId), clock.today(), MovementSource.DELETE)
        paymentDao.softDeleteForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId, ts)
        saleDao.update(sale.copy(deletedAt = ts))
        SaveResult.Success(saleId)
    }

    /** Undoes [delete]: takes the items out of stock again and restores the payments deleted with it. */
    suspend fun restore(saleId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val sale = saleDao.getById(saleId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val ts = sale.deletedAt ?: return@run SaveResult.Success(saleId)
        val lines = saleDao.getLines(saleId)
        val warnings = stock.negativeStockWarnings(lines.baseByItem())
        for (line in lines) {
            stock.change(line.itemId, -line.baseQuantity(), MovementSource.SALE, saleId, sale.date)
        }
        paymentDao.restoreForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId, ts)
        val paid = paymentDao.sumForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId)
        saleDao.update(sale.copy(deletedAt = null, amountPaid = paid, status = PaymentStatusCalculator.forSale(sale.totalAmount, paid)))
        SaveResult.Success(saleId, warnings)
    }

    private suspend fun validateHeader(input: SaleInput): MutableList<ValidationError> {
        val errors = mutableListOf<ValidationError>()
        if (input.deliveryFeeCharged < 0) errors += ValidationError.MustNotBeNegative(Field.DELIVERY_FEE)
        if (input.customerId != null && customerDao.getById(input.customerId) == null) errors += ValidationError.Required(Field.CUSTOMER)
        return errors
    }

    private suspend fun takeOut(saleId: Long, lines: List<ResolvedLine>, date: LocalDate) {
        for (line in lines) {
            val updated = stock.change(line.item.id, -line.baseQuantity, MovementSource.SALE, saleId, date)
            saleDao.insertLine(
                SaleLine(
                    saleId = saleId, itemId = line.item.id, unitId = line.unit.id, quantity = line.quantity,
                    unitPrice = line.price, lineTotal = line.lineTotal,
                    costAtSale = WeightedAverageCost.costOf(line.baseQuantity, updated.averageCost),
                    conversionToBaseUnit = line.unit.conversionToBaseUnit,
                )
            )
        }
    }

    private suspend fun putBack(saleId: Long, lines: List<SaleLine>, date: LocalDate, source: MovementSource) {
        for (line in lines) stock.change(line.itemId, line.baseQuantity(), source, saleId, date)
    }

    private fun SaleLine.baseQuantity() = Quantity.round(quantity * conversionToBaseUnit)
    private fun List<SaleLine>.baseByItem() = groupBy { it.itemId }.mapValues { (_, l) -> l.sumOf { it.baseQuantity() } }
}
