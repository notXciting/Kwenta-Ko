package com.kwentako.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kwentako.app.R
import com.kwentako.app.util.Money
import java.time.LocalDate

/** A transaction a payment can be applied to (for "apply to a specific sale/purchase"). */
data class PaymentTarget(val id: Long, val label: String, val balance: Long)

/**
 * Amount + date + note. With [targets], the owner can choose "oldest first" (target = null)
 * or one specific transaction. "Pay full balance" fills the exact amount.
 */
@Composable
fun PaymentDialog(
    title: String,
    balance: Long,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSave: (amount: Long, date: LocalDate, note: String, targetId: Long?) -> Unit,
    targets: List<PaymentTarget> = emptyList(),
) {
    var amount by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(today) }
    var note by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<PaymentTarget?>(null) }
    val maxAmount = target?.balance ?: balance
    val parsed = Money.parse(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow(stringResource(R.string.balance), money(maxAmount), bold = true)
                MoneyField(stringResource(R.string.field_amount), amount, { amount = it }, isError = parsed != null && parsed > maxAmount,
                    supporting = if (parsed != null && parsed > maxAmount) uiText(R.string.error_overpayment, money(maxAmount)).asString() else null)
                AssistChip(onClick = { amount = moneyInput(maxAmount) }, label = { Text(stringResource(R.string.pay_full_balance)) })
                DateField(stringResource(R.string.field_date), date, { date = it })
                TextInput(stringResource(R.string.field_note), note, { note = it })
                if (targets.size > 1) {
                    Text(stringResource(R.string.payment_apply_to), style = MaterialTheme.typography.titleSmall)
                    TargetRow(stringResource(R.string.payment_oldest_first), target == null) { target = null }
                    targets.forEach { t -> TargetRow("${t.label} · ${money(t.balance)}", target == t) { target = t } }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed != null && parsed > 0 && parsed <= maxAmount,
                onClick = { onSave(parsed!!, date, note, target?.id ?: targets.singleOrNull()?.id) },
            ) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun TargetRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
