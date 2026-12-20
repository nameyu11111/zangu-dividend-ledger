package com.zangu.ledger.data.notify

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
import androidx.core.content.ContextCompat
import com.zangu.ledger.MainActivity
import com.zangu.ledger.R
import com.zangu.ledger.domain.notify.AlertGroup
import com.zangu.ledger.domain.notify.Notifier

class LocalNotifier(private val context: Context) : Notifier {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        // 沿用旧渠道，保留用户在系统中设置的响铃和静音偏好。
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, "账本提醒", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "股息率达标与预计分红日提醒"
            lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        })
    }

    override fun canNotify(): Boolean = (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED) && manager.areNotificationsEnabled() &&
        (manager.getNotificationChannel(CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE) >
            NotificationManager.IMPORTANCE_NONE

    override fun post(group: AlertGroup, hideDetails: Boolean): Boolean = send(
        if (group.forecast) DIVIDEND else THRESHOLD,
        if (hideDetails) "攒股收息 · 新提醒" else group.title,
        if (hideDetails) "打开提醒中心查看详情" else group.body
    )

    override fun test() = send(TEST, "攒股收息 · 测试通知", "通知通道可用，点击返回提醒中心")

    override fun cancelAlerts() {
        manager.cancel(DIVIDEND)
        manager.cancel(THRESHOLD)
        manager.cancel(TEST)
    }

    @SuppressLint("MissingPermission")
    private fun send(id: Int, title: String, body: String): Boolean {
        if (!canNotify()) return false
        val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java).apply {
            action = if (id == TEST) OPEN_SETTINGS else OPEN_CENTER
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify).setContentTitle("攒股收息")
            .setContentText("有新的账本提醒").build()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open).setAutoCancel(true).build()
        return try {
            manager.notify(id, n)
            true
        } catch (_: SecurityException) { false }
    }

    companion object {
        const val CHANNEL = "yield_hit"
        const val OPEN_CENTER = "com.zangu.ledger.OPEN_REMINDERS"
        const val OPEN_SETTINGS = "com.zangu.ledger.OPEN_REMINDER_SETTINGS"
        private const val THRESHOLD = 2901
        private const val DIVIDEND = 2902
        private const val TEST = 2903
    }
}
