package com.kwentako.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.kwentako.app.R
import com.kwentako.app.util.Money
import java.time.LocalDate

/** The polite "please pay" message for a customer, in the app's language. */
object PaymentReminderMessage {
    fun build(context: Context, businessName: String, customerName: String, amount: Long, dueDate: LocalDate?): String {
        val store = businessName.trim().ifEmpty { context.getString(R.string.reminder_our_store) }
        val due = dueDate?.let { context.getString(R.string.reminder_due_part, it.display()) }.orEmpty()
        return context.getString(R.string.reminder_message, customerName.trim(), store, Money.format(amount), due)
    }
}

/** Opens the SMS app with [text] ready to send to [phone]. Returns false if no SMS app exists. */
fun Context.sendSms(phone: String, text: String): Boolean = try {
    startActivity(
        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone.trim())))
            .putExtra("sms_body", text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** Opens the share sheet (Messenger, Viber, SMS, …) with [text]. */
fun Context.shareText(text: String, chooserTitle: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
