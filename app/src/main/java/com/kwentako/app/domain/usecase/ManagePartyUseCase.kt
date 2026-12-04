package com.kwentako.app.domain.usecase

import com.kwentako.app.data.local.TransactionRunner
import com.kwentako.app.data.local.dao.CustomerDao
import com.kwentako.app.data.local.dao.SupplierDao
import com.kwentako.app.data.local.entity.Customer
import com.kwentako.app.data.local.entity.Supplier
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.AppClock
import javax.inject.Inject

data class PartyInput(val name: String, val phone: String? = null, val address: String? = null, val notes: String? = null)

enum class RemovalOutcome { DELETED, ARCHIVED }

/**
 * Customers and suppliers. Removing one that has transactions archives it instead of deleting,
 * so history and balances stay correct.
 */
class ManagePartyUseCase @Inject constructor(
    private val tx: TransactionRunner,
    private val customerDao: CustomerDao,
    private val supplierDao: SupplierDao,
    private val clock: AppClock,
) {
    suspend fun saveCustomer(id: Long?, input: PartyInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        if (input.name.isBlank()) return@run SaveResult.Invalid(ValidationError.Required(Field.NAME))
        if (id == null) {
            SaveResult.Success(
                customerDao.insert(
                    Customer(name = input.name.trim(), phone = input.phone.clean(), address = input.address.clean(), notes = input.notes.clean(), createdAt = clock.nowMillis())
                )
            )
        } else {
            val c = customerDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
            customerDao.update(c.copy(name = input.name.trim(), phone = input.phone.clean(), address = input.address.clean(), notes = input.notes.clean()))
            SaveResult.Success(id)
        }
    }

    suspend fun saveSupplier(id: Long?, input: PartyInput): SaveResult<Long> = tx.run<SaveResult<Long>> {
        if (input.name.isBlank()) return@run SaveResult.Invalid(ValidationError.Required(Field.NAME))
        if (id == null) {
            SaveResult.Success(
                supplierDao.insert(
                    Supplier(name = input.name.trim(), phone = input.phone.clean(), address = input.address.clean(), notes = input.notes.clean(), createdAt = clock.nowMillis())
                )
            )
        } else {
            val s = supplierDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
            supplierDao.update(s.copy(name = input.name.trim(), phone = input.phone.clean(), address = input.address.clean(), notes = input.notes.clean()))
            SaveResult.Success(id)
        }
    }

    /** Deletes the customer if they have no sales, otherwise archives them. */
    suspend fun removeCustomer(id: Long): SaveResult<RemovalOutcome> = tx.run<SaveResult<RemovalOutcome>> {
        val c = customerDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        if (customerDao.countSales(id) == 0) {
            customerDao.delete(c); SaveResult.Success(RemovalOutcome.DELETED)
        } else {
            customerDao.update(c.copy(isArchived = true)); SaveResult.Success(RemovalOutcome.ARCHIVED)
        }
    }

    /** Deletes the supplier if they have no purchases, otherwise archives them. */
    suspend fun removeSupplier(id: Long): SaveResult<RemovalOutcome> = tx.run<SaveResult<RemovalOutcome>> {
        val s = supplierDao.getById(id) ?: return@run SaveResult.Invalid(ValidationError.NotFound)
        if (supplierDao.countPurchases(id) == 0) {
            supplierDao.delete(s); SaveResult.Success(RemovalOutcome.DELETED)
        } else {
            supplierDao.update(s.copy(isArchived = true)); SaveResult.Success(RemovalOutcome.ARCHIVED)
        }
    }

    private fun String?.clean() = this?.trim()?.ifEmpty { null }
}
