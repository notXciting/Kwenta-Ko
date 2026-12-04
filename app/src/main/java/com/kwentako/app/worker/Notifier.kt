package com.kwentako.app.worker

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kwentako.app.MainActivity
import com.kwentako.app.R
import com.kwentako.app.domain.logic.Notice
import com.kwentako.app.domain.logic.NoticeChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Creates the "KwentaKo …" channels and posts reminders. Each notice is posted with its stable key as
 * the tag, so a later run replaces it, and reminders that no longer apply (e.g. paid) are removed.
 */
@Singleton
class Notifier @Inject constructor(@ApplicationContext private val context: Context) {

    private val manager get() = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        manager.deleteNotificationChannel("kwentako_vehicle") // vehicle features were removed
        listOf(
            NoticeChannel.PAYMENTS to R.string.channel_payments,
            NoticeChannel.STOCK to R.string.channel_stock,
            NoticeChannel.EXPENSES to R.string.channel_expenses,
            NoticeChannel.BACKUP to R.string.channel_backup,
        ).forEach { (channel, name) ->
            manager.createNotificationChannel(
                NotificationChannel(channel.id(), context.getString(name), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.channel_description)
                }
            )
        }
    }

    /** True when the user allows notifications (Android 13+ needs the runtime permission). */
    fun canPost(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Shows [notices] (at most [MAX_PER_CHANNEL] per channel) and removes earlier daily-check reminders
     * that are no longer in the list.
     */
    fun showDailyCheck(notices: List<Notice>) {
        if (!canPost()) return
        val shown = notices.groupBy { it.channel }.flatMap { (_, list) -> list.take(MAX_PER_CHANNEL) }
        shown.forEach(::post)
        val keep = shown.map { it.key }.toSet() + Notice.EndOfDay.key + Notice.AutoBackupFailed.key
        manager.activeNotifications.filter { it.tag != null && it.tag !in keep }.forEach { manager.cancel(it.tag, it.id) }
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    fun post(notice: Notice) {
        if (!canPost()) return
        val text = NoticeText.of(context, notice)
        val builder = NotificationCompat.Builder(context, notice.channel.id())
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.kwentako_green))
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.body))
            .setContentIntent(openIntent(notice.key, text.route))
            .setAutoCancel(true)
            .setGroup(notice.channel.id())
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        text.actionLabel?.let { builder.addAction(0, it, openIntent(notice.key + "-action", text.route)) }
        NotificationManagerCompat.from(context).notify(notice.key, notice.channel.ordinal, builder.build())
    }

    /** Removes [notice] if it is showing (e.g. a backup warning after a backup worked again). */
    fun cancel(notice: Notice) = NotificationManagerCompat.from(context).cancel(notice.key, notice.channel.ordinal)

    private fun openIntent(requestKey: String, route: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, requestKey.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        const val MAX_PER_CHANNEL = 8
        fun NoticeChannel.id() = "kwentako_" + name.lowercase()
    }
}
