package com.kwentako.app.domain.model

/** Form fields a validation error can point at (the UI maps these to string resources). */
enum class Field {
    NAME, AMOUNT, QUANTITY, PRICE, ITEM, UNIT, LINES, SUPPLIER, CUSTOMER, CATEGORY, BASE_UNIT,
    CONVERSION, CUSTOM_NAME, DELIVERY_FEE, AMOUNT_PAID, RECURRING_INTERVAL, QUANTITY_CHANGE, TITLE, INTERVAL, THRESHOLD,
}

/** Why a save was refused. Nothing is written when any of these are returned. */
sealed interface ValidationError {
    data class Required(val field: Field) : ValidationError
    data class MustBePositive(val field: Field) : ValidationError
    data class MustNotBeNegative(val field: Field) : ValidationError
    /** Payment larger than what is still owed. */
    data class Overpayment(val balance: Long) : ValidationError
    /** An edit would make the total smaller than what was already paid. */
    data class PaymentsExceedTotal(val alreadyPaid: Long, val newTotal: Long) : ValidationError
    data class DuplicateName(val existingId: Long, val existingIsArchived: Boolean) : ValidationError
    data object NotFound : ValidationError
    data object UnitDoesNotMatchItem : ValidationError
    /** Record is still referenced; archive it instead of deleting. */
    data object InUse : ValidationError
    data object NothingToPay : ValidationError
}

/** Something the owner should know about, but which does not block the save. */
sealed interface SaveWarning {
    data class NegativeStock(val itemId: Long, val itemName: String, val resultingStock: Double) : SaveWarning
}

sealed interface SaveResult<out T> {
    data class Success<T>(val value: T, val warnings: List<SaveWarning> = emptyList()) : SaveResult<T>
    data class Invalid(val errors: List<ValidationError>) : SaveResult<Nothing> {
        constructor(error: ValidationError) : this(listOf(error))
    }

    val isSuccess: Boolean get() = this is Success
    fun valueOrNull(): T? = (this as? Success)?.value
}
