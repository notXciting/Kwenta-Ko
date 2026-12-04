package com.kwentako.app.data.repository

import com.kwentako.app.data.local.dao.CustomerDao
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.ItemDao
import com.kwentako.app.data.local.dao.PaymentDao
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.dao.StockDao
import com.kwentako.app.data.local.dao.SupplierDao
import com.kwentako.app.data.local.entity.PaymentType
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/*
 * Read-side repositories: observable queries for the UI.
 * All writes go through the use cases in domain/usecase so business rules live in one place.
 */

@Singleton
class InventoryRepository @Inject constructor(
    private val itemDao: ItemDao,
    private val stockDao: StockDao,
    private val purchaseDao: PurchaseDao,
) {
    fun items(query: String = "") = itemDao.observeActiveWithUnits(query)
    fun item(id: Long) = itemDao.observeWithUnits(id)
    fun lowStock() = itemDao.observeLowStock()
    fun movements(itemId: Long) = stockDao.observeMovements(itemId)
    fun adjustments(itemId: Long) = stockDao.observeAdjustments(itemId)
    fun priceHistory(itemId: Long) = purchaseDao.observePriceHistory(itemId)
}

@Singleton
class PartyRepository @Inject constructor(
    private val customerDao: CustomerDao,
    private val supplierDao: SupplierDao,
    private val paymentDao: PaymentDao,
) {
    fun customers(query: String = "") = customerDao.observeActive(query)
    fun suppliers(query: String = "") = supplierDao.observeActive(query)
    fun customerBalances() = customerDao.observeBalances()
    fun supplierBalances() = supplierDao.observeBalances()
    fun customerPayments(customerId: Long) = paymentDao.observeForParty(PaymentType.RECEIVED_FROM_CUSTOMER, customerId)
    fun supplierPayments(supplierId: Long) = paymentDao.observeForParty(PaymentType.PAID_TO_SUPPLIER, supplierId)
    suspend fun customer(id: Long) = customerDao.getById(id)
    suspend fun supplier(id: Long) = supplierDao.getById(id)
}

@Singleton
class TransactionRepository @Inject constructor(
    private val saleDao: SaleDao,
    private val purchaseDao: PurchaseDao,
    private val paymentDao: PaymentDao,
) {
    fun sales(from: LocalDate, to: LocalDate, customerId: Long? = null, itemId: Long? = null) =
        saleDao.observeInRange(from, to, customerId, itemId)
    fun purchases(from: LocalDate, to: LocalDate, supplierId: Long? = null, itemId: Long? = null) =
        purchaseDao.observeInRange(from, to, supplierId, itemId)
    fun sale(id: Long) = saleDao.observeWithLines(id)
    fun purchase(id: Long) = purchaseDao.observeWithLines(id)
    fun salesOfCustomer(customerId: Long) = saleDao.observeForCustomer(customerId)
    fun purchasesOfSupplier(supplierId: Long) = purchaseDao.observeForSupplier(supplierId)
    fun openSales() = saleDao.observeOpen()
    fun openPurchases() = purchaseDao.observeOpen()
    fun salePayments(saleId: Long) = paymentDao.observeForReference(PaymentType.RECEIVED_FROM_CUSTOMER, saleId)
    fun purchasePayments(purchaseId: Long) = paymentDao.observeForReference(PaymentType.PAID_TO_SUPPLIER, purchaseId)
}

@Singleton
class ExpenseRepository @Inject constructor(
    private val expenseDao: ExpenseDao,
    private val categoryDao: ExpenseCategoryDao,
) {
    fun activeCategories() = categoryDao.observeActive()
    fun allCategories() = categoryDao.observeAll()
    fun expenses(from: LocalDate, to: LocalDate, categoryId: Long? = null, linkedOnly: Boolean = false, query: String = "") =
        expenseDao.observeFiltered(from, to, categoryId, linkedOnly, query)
    /** Delivery costs of a sale or pickup costs of a purchase. */
    fun linkedTo(saleId: Long? = null, purchaseId: Long? = null) = expenseDao.observeLinked(saleId, purchaseId)
    fun categoryTotals(from: LocalDate, to: LocalDate) = expenseDao.observeCategoryTotals(from, to)
    fun totals(from: LocalDate, to: LocalDate) = expenseDao.observeTotals(from, to)
    suspend fun namesInCategory(categoryId: Long, from: LocalDate, to: LocalDate) = expenseDao.namesInCategory(categoryId, from, to)
}

