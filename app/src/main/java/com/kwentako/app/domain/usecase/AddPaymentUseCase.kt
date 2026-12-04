package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.entity.Payment
import com.kwentako.app.data.local.entity.PaymentType
import com.kwentako.app.domain.logic.PaymentStatusCalculator
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import java.time.LocalDate
import javax.inject.Inject

/**
 * Later payments on sales (money received) and purchases (money paid), including spreading one
 * payment over several open transactions oldest-first. Overpayment is refused with the balance,
 * so the UI can offer to enter the exact amount instead.
 */
class AddPaymentUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val paymentDao: PaymentDao,
    private val saleDao: SaleDao,
    private val purchaseDao: PurchaseDao,
    private val clock: AppClock,
) {
    /** Records a payment received for one sale. */
    suspend fun receiveForSale(saleId: Long, amount: Long, date: LocalDate, note: String? = null): SaveResult<Long> =
        tx.run<SaveResult<Long>> {
            if (amount <= 0) return@run SaveResult.Invalid(ValidationError.MustBePositive(Field.AMOUNT))
            val sale = saleDao.getById(saleId)?.takeIf { it.deletedAt == null }
                ?: return@run SaveResult.Invalid(ValidationError.NotFound)
            val balance = PaymentStatusCalculator.balance(sale.totalAmount, sale.amountPaid)
            when {
                balance == 0L -> SaveResult.Invalid(ValidationError.NothingToPay)
                amount > balance -> SaveResult.Invalid(ValidationError.Overpayment(balance))
                else -> {
                    val id = insert(PaymentType.RECEIVED_FROM_CUSTOMER, saleId, sale.customerId, amount, date, note)
                    refreshSale(saleId)
                    SaveResult.Success(id)
                }
            }
        }

    /** Records a payment made for one purchase. */
    suspend fun payForPurchase(purchaseId: Long, amount: Long, date: LocalDate, note: String? = null): SaveResult<Long> =
        tx.run<SaveResult<Long>> {
            if (amount <= 0) return@run SaveResult.Invalid(ValidationError.MustBePositive(Field.AMOUNT))
            val purchase = purchaseDao.getById(purchaseId)?.takeIf { it.deletedAt == null }
                ?: return@run SaveResult.Invalid(ValidationError.NotFound)
            val balance = PaymentStatusCalculator.balance(purchase.totalAmount, purchase.amountPaid)
            when {
                balance == 0L -> SaveResult.Invalid(ValidationError.NothingToPay)
                amount > balance -> SaveResult.Invalid(ValidationError.Overpayment(balance))
                else -> {
                    val id = insert(PaymentType.PAID_TO_SUPPLIER, purchaseId, purchase.supplierId, amount, date, note)
                    refreshPurchase(purchaseId)
                    SaveResult.Success(id)
                }
            }
        }

    /**
     * "Receive Payment" from a customer: applied to the oldest unpaid sale first, then the next,
     * until the amount is used up. Refused if it is more than the customer's total balance.
     * @return ids of the payment rows created (one per sale touched).
     */
    suspend fun receiveFromCustomer(customerId: Long, amount: Long, date: LocalDate, note: String? = null): SaveResult<List<Long>> =
        tx.run<SaveResult<List<Long>>> {
            if (amount <= 0) return@run SaveResult.Invalid(ValidationError.MustBePositive(Field.AMOUNT))
            val open = saleDao.getOpenForCustomer(customerId)
            val totalBalance = open.sumOf { PaymentStatusCalculator.balance(it.totalAmount, it.amountPaid) }
            if (totalBalance == 0L) return@run SaveResult.Invalid(ValidationError.NothingToPay)
            if (amount > totalBalance) return@run SaveResult.Invalid(ValidationError.Overpayment(totalBalance))
            var left = amount
            val ids = mutableListOf<Long>()
            for (sale in open) {
                if (left == 0L) break
                val part = minOf(left, PaymentStatusCalculator.balance(sale.totalAmount, sale.amountPaid))
                ids += insert(PaymentType.RECEIVED_FROM_CUSTOMER, sale.id, customerId, part, date, note)
                refreshSale(sale.id)
                left -= part
            }
            SaveResult.Success(ids)
        }

    /** "Pay Supplier": applied to the oldest unpaid purchase first. */
    suspend fun payToSupplier(supplierId: Long, amount: Long, date: LocalDate, note: String? = null): SaveResult<List<Long>> =
        tx.run<SaveResult<List<Long>>> {
            if (amount <= 0) return@run SaveResult.Invalid(ValidationError.MustBePositive(Field.AMOUNT))
            val open = purchaseDao.getOpenForSupplier(supplierId)
            val totalBalance = open.sumOf { PaymentStatusCalculator.balance(it.totalAmount, it.amountPaid) }
            if (totalBalance == 0L) return@run SaveResult.Invalid(ValidationError.NothingToPay)
            if (amount > totalBalance) return@run SaveResult.Invalid(ValidationError.Overpayment(totalBalance))
            var left = amount
            val ids = mutableListOf<Long>()
            for (purchase in open) {
                if (left == 0L) break
                val part = minOf(left, PaymentStatusCalculator.balance(purchase.totalAmount, purchase.amountPaid))
                ids += insert(PaymentType.PAID_TO_SUPPLIER, purchase.id, supplierId, part, date, note)
                refreshPurchase(purchase.id)
                left -= part
            }
            SaveResult.Success(ids)
        }

    /** Soft-deletes one payment and recomputes its transaction's balance and status. */
    suspend fun deletePayment(paymentId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val p = paymentDao.getById(paymentId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        paymentDao.update(p.copy(deletedAt = clock.nowMillis()))
        refresh(p)
        SaveResult.Success(paymentId)
    }

    /** Undoes [deletePayment]; refused if the balance has since been paid by other payments. */
    suspend fun restorePayment(paymentId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val p = paymentDao.getById(paymentId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        if (p.deletedAt == null) return@run SaveResult.Success(paymentId)
        val totals = when (p.type) {
            PaymentType.RECEIVED_FROM_CUSTOMER -> saleDao.getById(p.referenceId)?.let { it.totalAmount to it.amountPaid }
            PaymentType.PAID_TO_SUPPLIER -> purchaseDao.getById(p.referenceId)?.let { it.totalAmount to it.amountPaid }
        } ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val balance = PaymentStatusCalculator.balance(totals.first, totals.second)
        if (p.amount > balance) return@run SaveResult.Invalid(ValidationError.Overpayment(balance))
        paymentDao.update(p.copy(deletedAt = null))
        refresh(p)
        SaveResult.Success(paymentId)
    }

    private suspend fun insert(type: PaymentType, refId: Long, partyId: Long?, amount: Long, date: LocalDate, note: String?) =
        paymentDao.insert(
            Payment(
                type = type, referenceId = refId, partyId = partyId, amount = amount, date = date,
                note = note?.trim()?.ifEmpty { null }, createdAt = clock.nowMillis(),
            )
        )

    private suspend fun refresh(p: Payment) = when (p.type) {
        PaymentType.RECEIVED_FROM_CUSTOMER -> refreshSale(p.referenceId)
        PaymentType.PAID_TO_SUPPLIER -> refreshPurchase(p.referenceId)
    }

    private suspend fun refreshSale(saleId: Long) {
        val sale = saleDao.getById(saleId) ?: return
        val paid = paymentDao.sumForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId)
        saleDao.update(sale.copy(amountPaid = paid, status = PaymentStatusCalculator.forSale(sale.totalAmount, paid)))
    }

    private suspend fun refreshPurchase(purchaseId: Long) {
        val purchase = purchaseDao.getById(purchaseId) ?: return
        val paid = paymentDao.sumForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId)
        purchaseDao.update(purchase.copy(amountPaid = paid, status = PaymentStatusCalculator.forPurchase(purchase.totalAmount, paid)))
    }
}
