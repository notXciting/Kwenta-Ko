package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.ExpenseCategoryDao
import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.data.local.entity.ExpenseCategory
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.StringResolver
import javax.inject.Inject

/**
 * Add, rename, archive, reorder and delete expense categories.
 *
 * - Names are unique ignoring case ("rent" duplicates "Rent").
 * - Archiving only hides a category from pickers; its expenses stay in lists and reports.
 * - A category can be hard-deleted only if no expense (even a deleted one awaiting undo) uses it.
 */
class ManageExpenseCategoryUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val categoryDao: ExpenseCategoryDao,
) {
    /** Adds a new category at the end of the list. Rejects duplicates case-insensitively. */
    suspend fun add(name: String, icon: String? = null): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val clean = normalize(name) ?: return@run SaveResult.Invalid(ValidationError.Required(Field.CATEGORY))
        categoryDao.findByName(clean)?.let { return@run SaveResult.Invalid(ValidationError.DuplicateName(it.id, it.isArchived)) }
        SaveResult.Success(categoryDao.insert(ExpenseCategory(name = clean, icon = icon, sortOrder = categoryDao.maxSortOrder() + 1)))
    }

    /**
     * For "+ New category" typed on the Add Expense screen: returns the existing category with that
     * name (un-archiving it if needed) or creates it.
     */
    suspend fun getOrCreate(name: String): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val clean = normalize(name) ?: return@run SaveResult.Invalid(ValidationError.Required(Field.CATEGORY))
        val existing = categoryDao.findByName(clean)
        when {
            existing == null -> add(clean)
            existing.isArchived -> { categoryDao.update(existing.copy(isArchived = false)); SaveResult.Success(existing.id) }
            else -> SaveResult.Success(existing.id)
        }
    }

    suspend fun rename(id: Long, newName: String): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val clean = normalize(newName) ?: return@run SaveResult.Invalid(ValidationError.Required(Field.CATEGORY))
        val category = categoryDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        val clash = categoryDao.findByName(clean)
        if (clash != null && clash.id != id) return@run SaveResult.Invalid(ValidationError.DuplicateName(clash.id, clash.isArchived))
        categoryDao.update(category.copy(name = clean))
        SaveResult.Success(id)
    }

    suspend fun setArchived(id: Long, archived: Boolean): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val category = categoryDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        categoryDao.update(category.copy(isArchived = archived))
        SaveResult.Success(id)
    }

    /** Saves the order shown on the Manage Categories screen. */
    suspend fun reorder(idsInOrder: List<Long>) {
        tx.run {
            idsInOrder.forEachIndexed { index, id ->
                categoryDao.getById(id)?.takeIf { it.sortOrder != index }?.let { categoryDao.update(it.copy(sortOrder = index)) }
            }
        }
    }

    /** Hard delete; refused with [ValidationError.InUse] when expenses use the category (archive instead). */
    suspend fun delete(id: Long): SaveResult<Long> = tx.run<SaveResult<Long>> {
        val category = categoryDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        if (categoryDao.countExpenses(id) > 0) return@run SaveResult.Invalid(ValidationError.InUse)
        categoryDao.delete(category)
        SaveResult.Success(id)
    }

    private fun normalize(name: String): String? = name.trim().replace(Regex("\\s+"), " ").ifEmpty { null }
}

/** Seeds the default expense categories on first launch (idempotent). */
class SeedDefaultsUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val categoryDao: ExpenseCategoryDao,
    private val strings: StringResolver,
) {
    suspend operator fun invoke() {
        tx.run {
            if (categoryDao.count() > 0) return@run
            DefaultCategory.entries.forEachIndexed { index, key ->
                categoryDao.insert(
                    ExpenseCategory(name = strings.defaultCategoryName(key), isDefault = true, sortOrder = index, systemKey = key.name)
                )
            }
        }
    }
}
