package com.kwentako.app.domain.logic

import com.kwentako.app.data.local.entity.PurchaseStatus
import com.kwentako.app.data.local.entity.SaleStatus

object PaymentStatusCalculator {
    /** Remaining balance = total − paid, never below zero. */
    fun balance(total: Long, paid: Long): Long = (total - paid).coerceAtLeast(0)

    /** PAID when fully paid (a ₱0 sale counts as paid), UTANG when nothing paid, else PARTIAL. */
    fun forSale(total: Long, paid: Long): SaleStatus = when {
        paid >= total -> SaleStatus.PAID
        paid <= 0 -> SaleStatus.UTANG
        else -> SaleStatus.PARTIAL
    }

    /** PAID when fully paid, UNPAID when nothing paid, else PARTIAL. */
    fun forPurchase(total: Long, paid: Long): PurchaseStatus = when {
        paid >= total -> PurchaseStatus.PAID
        paid <= 0 -> PurchaseStatus.UNPAID
        else -> PurchaseStatus.PARTIAL
    }
}
