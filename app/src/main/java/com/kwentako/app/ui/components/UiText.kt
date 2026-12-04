package com.kwentako.app.ui.components

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.kwentako.app.R
import com.kwentako.app.domain.model.Field
import com.kwentako.app.domain.model.SaveResult
import com.kwentako.app.domain.model.SaveWarning
import com.kwentako.app.domain.model.ValidationError
import com.kwentako.app.util.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Text that ViewModels can produce without a Context; resolved in the UI. */
sealed interface UiText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText
    data class Raw(val text: String) : UiText
    data class Joined(val parts: List<UiText>) : UiText

    fun resolve(context: Context): String = when (this) {
        is Raw -> text
        is Joined -> parts.joinToString(separator = "\n") { it.resolve(context) }
        is Res -> context.getString(id, *args.map { if (it is UiText) it.resolve(context) else it }.toTypedArray())
    }
}

fun uiText(@StringRes id: Int, vararg args: Any): UiText = UiText.Res(id, args.toList())

@Composable
fun UiText.asString(): String = resolve(LocalContext.current)

/**
 * App-wide snackbar messages with optional Undo. Undo actions run in an app-level scope so they
 * still work after the screen that deleted something has closed.
 */
@Singleton
class UserMessenger @Inject constructor() {
    data class Message(val text: UiText, val undo: (suspend () -> Unit)? = null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val channel = Channel<Message>(Channel.BUFFERED)
    val messages = channel.receiveAsFlow()

    fun show(text: UiText) { channel.trySend(Message(text)) }

    fun showUndo(text: UiText, undo: suspend () -> Unit) { channel.trySend(Message(text, undo)) }

    fun showWarnings(warnings: List<SaveWarning>) = warnings.forEach { show(it.toUiText()) }

    fun runUndo(action: suspend () -> Unit) { scope.launch { action() } }
}

@StringRes
fun Field.label(): Int = when (this) {
    Field.NAME -> R.string.field_name
    Field.AMOUNT -> R.string.field_amount
    Field.QUANTITY -> R.string.field_quantity
    Field.PRICE -> R.string.field_price
    Field.ITEM -> R.string.field_item
    Field.UNIT -> R.string.field_unit
    Field.LINES -> R.string.field_lines
    Field.SUPPLIER -> R.string.field_supplier
    Field.CUSTOMER -> R.string.field_customer
    Field.CATEGORY -> R.string.field_category
    Field.BASE_UNIT -> R.string.field_base_unit
    Field.CONVERSION -> R.string.field_conversion
    Field.CUSTOM_NAME -> R.string.field_custom_name
    Field.DELIVERY_FEE -> R.string.field_delivery_fee
    Field.AMOUNT_PAID -> R.string.field_amount_paid
    Field.RECURRING_INTERVAL -> R.string.field_recurring_interval
    Field.QUANTITY_CHANGE -> R.string.field_quantity_change
    Field.TITLE -> R.string.field_title
    Field.INTERVAL -> R.string.field_interval
    Field.THRESHOLD -> R.string.field_threshold
}

fun ValidationError.toUiText(): UiText = when (this) {
    is ValidationError.Required -> uiText(R.string.error_required, uiText(field.label()))
    is ValidationError.MustBePositive -> uiText(R.string.error_must_be_positive, uiText(field.label()))
    is ValidationError.MustNotBeNegative -> uiText(R.string.error_not_negative, uiText(field.label()))
    is ValidationError.Overpayment -> uiText(R.string.error_overpayment, Money.format(balance))
    is ValidationError.PaymentsExceedTotal -> uiText(R.string.error_payments_exceed_total, Money.format(alreadyPaid))
    is ValidationError.DuplicateName -> uiText(if (existingIsArchived) R.string.error_duplicate_archived else R.string.error_duplicate)
    ValidationError.NotFound -> uiText(R.string.error_not_found)
    ValidationError.UnitDoesNotMatchItem -> uiText(R.string.error_unit_mismatch)
    ValidationError.InUse -> uiText(R.string.error_in_use)
    ValidationError.NothingToPay -> uiText(R.string.error_nothing_to_pay)
}

fun SaveWarning.toUiText(): UiText = when (this) {
    is SaveWarning.NegativeStock -> uiText(R.string.warning_negative_stock, itemName, formatQty(resultingStock))
}

/** All errors of a failed result as one message (one per line). */
fun SaveResult.Invalid.toUiText(): UiText =
    errors.distinct().map { it.toUiText() }.let { if (it.size == 1) it.first() else UiText.Joined(it) }
