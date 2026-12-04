package com.kwentako.app.usecase

import com.kwentako.app.data.local.entity.DefaultCategory
import com.kwentako.app.data.local.entity.PaymentMethod
import com.kwentako.app.data.local.entity.RecurringInterval
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.domain.usecase.ExpenseInput
import com.kwentako.app.testutil.DbTest
import com.kwentako.app.testutil.errors
import com.kwentako.app.testutil.ok
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpensesTest : DbTest() {

    private suspend fun rentId() = requireNotNull(db.expenseCategoryDao().getBySystemKey(DefaultCategory.RENT.name)).id

    @Test fun seedsDefaultCategoriesOnce() = test {
        seedDefaults()
        seedDefaults()
        val all = db.expenseCategoryDao().observeAll().first()
        assertEquals(12, all.size) // 11 originals + Gas
        assertTrue(all.all { it.isDefault })
        assertEquals("Transport", db.expenseCategoryDao().getBySystemKey(DefaultCategory.TRANSPORT.name)!!.name)
    }

    @Test fun customNameAndNewCategorySaveAndAppearInTotals() = test {
        seedDefaults()
        val id = expenses.create(
            ExpenseInput(name = "Ice for delivery", amount = 150_00, date = today, newCategoryName = "  Ice  ", paymentMethod = PaymentMethod.GCASH)
        ).ok()
        val expense = db.expenseDao().getById(id)!!
        val category = db.expenseCategoryDao().getById(expense.categoryId)!!
        assertEquals("Ice", category.name)
        assertEquals("Ice for delivery", expense.name)
        assertEquals(PaymentMethod.GCASH, expense.paymentMethod)

        val totals = db.expenseDao().categoryTotals(today, today)
        assertEquals(150_00L, totals.single { it.categoryName == "Ice" }.total)
        assertEquals("Ice for delivery", db.expenseDao().namesInCategory(category.id, today, today).single().name)

        // Typing an existing name in any case reuses that category
        val second = expenses.create(ExpenseInput(name = "June rent", amount = 5_000_00, date = today, newCategoryName = "rent")).ok()
        assertEquals(rentId(), db.expenseDao().getById(second)!!.categoryId)
        assertEquals(13, db.expenseCategoryDao().count())
    }

    @Test fun requiredFieldsValidated() = test {
        seedDefaults()
        val errors = expenses.create(ExpenseInput(name = " ", amount = 0, date = today, isRecurring = true)).errors()
        assertTrue(errors.contains(ValidationError.Required(Field.NAME)))
        assertTrue(errors.contains(ValidationError.MustBePositive(Field.AMOUNT)))
        assertTrue(errors.contains(ValidationError.Required(Field.CATEGORY)))
        assertTrue(errors.contains(ValidationError.Required(Field.RECURRING_INTERVAL)))
    }

    @Test fun duplicateCategoryNamesRejectedIgnoringCase() = test {
        seedDefaults()
        assertTrue(categories.add("RENT").errors().single() is ValidationError.DuplicateName)
        assertTrue(categories.add(" rent ").errors().single() is ValidationError.DuplicateName)
        val water = db.expenseCategoryDao().getBySystemKey(DefaultCategory.WATER.name)!!.id
        assertTrue(categories.rename(water, "electricity").errors().single() is ValidationError.DuplicateName)
        categories.rename(water, "WATER").ok() // renaming to itself with new case is fine
        categories.add("Ice").ok()
        assertTrue(categories.add("ICE").errors().single() is ValidationError.DuplicateName)
    }

    @Test fun archivingCategoryKeepsPastExpensesAndReports() = test {
        seedDefaults()
        val rent = rentId()
        val expenseId = expenses.create(ExpenseInput(name = "November rent", amount = 5_000_00, date = today, categoryId = rent)).ok()
        categories.setArchived(rent, true).ok()

        assertFalse(db.expenseCategoryDao().observeActive().first().any { it.id == rent })
        val total = db.expenseDao().categoryTotals(today, today).single { it.categoryId == rent }
        assertEquals(5_000_00L, total.total)
        assertTrue(total.isArchived)
        val listed = db.expenseDao().observeFiltered(today, today).first()
        assertEquals(expenseId, listed.single().expense.id)
        assertEquals(5_000_00L, db.expenseDao().totals(today, today).total)
    }

    @Test fun categoryWithExpensesCannotBeDeleted() = test {
        seedDefaults()
        val rent = rentId()
        expenses.create(ExpenseInput(name = "Rent", amount = 1_00, date = today, categoryId = rent)).ok()
        assertEquals(listOf(ValidationError.InUse), categories.delete(rent).errors())
        val unused = categories.add("Unused").ok()
        categories.delete(unused).ok()
    }

    @Test fun reorderCategories() = test {
        seedDefaults()
        val ids = db.expenseCategoryDao().observeActive().first().map { it.id }
        categories.reorder(ids.reversed())
        assertEquals(ids.reversed(), db.expenseCategoryDao().observeActive().first().map { it.id })
    }

    @Test fun suggestionsRememberLastCategoryAndAmount() = test {
        seedDefaults()
        val ice = categories.add("Ice").ok()
        expenses.create(ExpenseInput(name = "Ice for delivery", amount = 150_00, date = today.minusDays(2), categoryId = ice)).ok()
        expenses.create(ExpenseInput(name = "ice for delivery", amount = 200_00, date = today, categoryId = ice)).ok()
        expenses.create(ExpenseInput(name = "Electric bill", amount = 2_000_00, date = today, categoryId = rentId())).ok()

        val s = expenses.suggestions("ice").single()
        assertEquals(200_00L, s.amount)
        assertEquals(ice, s.categoryId)
        assertEquals(2, expenses.suggestions("").size) // two distinct names, case-insensitive
    }

    @Test fun editDeleteAndUndo() = test {
        seedDefaults()
        val id = expenses.create(
            ExpenseInput(name = "Rent", amount = 5_000_00, date = today, categoryId = rentId(), isRecurring = true, recurringInterval = RecurringInterval.MONTHLY)
        ).ok()
        expenses.edit(id, ExpenseInput(name = "Rent (Dec)", amount = 5_500_00, date = today, categoryId = rentId())).ok()
        val edited = db.expenseDao().getById(id)!!
        assertEquals("Rent (Dec)", edited.name)
        assertFalse(edited.isRecurring)
        assertEquals(5_500_00L, db.expenseDao().totals(today, today).total)

        expenses.delete(id).ok()
        assertEquals(0L, db.expenseDao().totals(today, today).total)
        expenses.restore(id).ok()
        assertEquals(5_500_00L, db.expenseDao().totals(today, today).total)
    }
}
