package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.dao.ExpenseDao
import com.kwentako.app.data.local.dao.PurchaseDao
import com.kwentako.app.data.local.dao.SaleDao
import com.kwentako.app.data.local.entity.Expense
import com.kwentako.app.data.local.entity.PaymentMethod
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.data.local.relation.ExpenseNameSuggestion
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import java.time.LocalDate
import javax.inject.Inject

/**
 * The Add Expense form. Give either [categoryId] or [newCategoryName] ("+ New category" typed on
 * the spot). An expense can optionally be for a delivery ([saleId]) or a pickup ([purchaseId]),
 * e.g. the gas used to deliver a sale; then it shows on that sale or purchase as its transport cost.
 */
data class ExpenseInput(
    val name: String,
    val amount: Long,
    val date: LocalDate,
    val categoryId: Long? = null,
    val newCategoryName: String? = null,
    val note: String? = null,
    val paymentMethod: PaymentMethod? = null,
    val receiptPhotoUri: String? = null,
    val purchaseId: Long? = null,
    val saleId: Long? = null,
    val isRecurring: Boolean = false,
    val recurringInterval: RecurringInterval? = null,
)

/**
 * General expenses of any kind (rent, ice, gas, permits…). Pickup costs linked to a purchase are
 * re-allocated into item cost after every change when "Include transport cost in item cost" is ON.
 */
class AddExpenseUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val expenseDao: ExpenseDao,
    private val categoryDao: ExpenseCategoryDao,
    private val saleDao: SaleDao,
    private val purchaseDao: PurchaseDao,
    private val categories: ManageExpenseCategoryUseCase,
    private val transport: ApplyTransportCostUseCase,
    private val clock: AppClock,
) {
    /** Saves a new expense, creating the typed category first if needed. */
    suspend fun create(input: ExpenseInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val errors = validate(input)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)
        val categoryId = when (val r = resolveCategory(input)) {
            is SaveResult.Success -> r.value
            is SaveResult.Invalid -> return@run r
        }
        val id = expenseDao.insert(toExpense(input, categoryId, base = null))
        input.purchaseId?.let { transport.reapply(it) }
        SaveResult.Success(id)
    }

    /** Edits an expense; pickup allocation follows if the linked purchase changed. */
    suspend fun edit(expenseId: Long, input: ExpenseInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val existing = expenseDao.getById(expenseId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val errors = validate(input)
        if (errors.isNotEmpty()) return@run SaveResult.Invalid(errors)
        val categoryId = when (val r = resolveCategory(input)) {
            is SaveResult.Success -> r.value
            is SaveResult.Invalid -> return@run r
        }
        expenseDao.update(toExpense(input, categoryId, base = existing))
        setOfNotNull(existing.purchaseId, input.purchaseId).forEach { transport.reapply(it) }
        SaveResult.Success(expenseId)
    }

    /** Soft-deletes an expense. Undo with [restore]. */
    suspend fun delete(expenseId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val e = expenseDao.getById(expenseId)?.takeIf { it.deletedAt == null }
            ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        expenseDao.update(e.copy(deletedAt = clock.nowMillis()))
        e.purchaseId?.let { transport.reapply(it) }
        SaveResult.Success(expenseId)
    }

    suspend fun restore(expenseId: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val e = expenseDao.getById(expenseId) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        if (e.deletedAt == null) return@run SaveResult.Success(expenseId)
        expenseDao.update(e.copy(deletedAt = null))
        e.purchaseId?.let { transport.reapply(it) }
        SaveResult.Success(expenseId)
    }

    /** Previously typed names starting with [prefix], with their last category and amount for pre-filling. */
    suspend fun suggestions(prefix: String, limit: Int = 8): List<ExpenseNameSuggestion> =
        expenseDao.suggestions(prefix.trim(), limit)

    private suspend fun validate(input: ExpenseInput): List<ValidationError> = buildList {
        if (input.name.isBlank()) add(ValidationError.Required(Field.NAME))
        if (input.amount <= 0) add(ValidationError.MustBePositive(Field.AMOUNT))
        if (input.categoryId == null && input.newCategoryName.isNullOrBlank()) add(ValidationError.Required(Field.CATEGORY))
        if (input.isRecurring && input.recurringInterval == null) add(ValidationError.Required(Field.RECURRING_INTERVAL))
        if (input.saleId != null && saleDao.getById(input.saleId) == null) add(ValidationError.NotFound)
        if (input.purchaseId != null && purchaseDao.getById(input.purchaseId) == null) add(ValidationError.NotFound)
    }

    private suspend fun resolveCategory(input: ExpenseInput): SaveResult<Long> {
        val newName = input.newCategoryName
        if (!newName.isNullOrBlank()) return categories.getOrCreate(newName)
        val id = requireNotNull(input.categoryId)
        return if (categoryDao.getById(id) != null) SaveResult.Success(id) else SaveResult.Invalid(ValidationError.Required(Field.CATEGORY))
    }

    private fun toExpense(input: ExpenseInput, categoryId: Long, base: Expense?) = Expense(
        id = base?.id ?: 0, categoryId = categoryId, name = input.name.trim(), amount = input.amount, date = input.date,
        note = input.note?.trim()?.ifEmpty { null }, paymentMethod = input.paymentMethod, receiptPhotoUri = input.receiptPhotoUri,
        purchaseId = input.purchaseId, saleId = input.saleId, isRecurring = input.isRecurring,
        recurringInterval = if (input.isRecurring) input.recurringInterval else null,
        createdAt = base?.createdAt ?: clock.nowMillis(),
    )
}
