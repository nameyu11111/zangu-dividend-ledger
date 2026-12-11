package com.zangu.ledger.data.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zangu.ledger.R
import com.zangu.ledger.domain.model.YieldHit
import com.zangu.ledger.domain.notify.Notifier

/**
 * 系统通知实现（方案1 就够用，不依赖服务器）。
 *
 * 注意：小米澎湃 OS 默认可能限制通知，首次弹通知前应引导用户允许；
 * 这里做能力探测，没有权限时静默降级为不弹（页面顶部提示条仍然会显示）。
 */
class LocalNotifier(private val context: Context) : Notifier {

    private val manager = NotificationManagerCompat.from(context)

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "账本提醒", NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "加仓阈值与分红到账提醒" }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun canNotify(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return manager.areNotificationsEnabled()
    }

    override fun notifyHits(hits: List<YieldHit>) {
        if (hits.isEmpty() || !canNotify()) return
        ensureChannel()
        val title = if (hits.size == 1) "${hits[0].name} 达到加仓条件"
                    else "${hits.size} 只达到加仓条件"
        val body = hits.take(3).joinToString("、") {
            "${it.name} ${percent(it.currentYield)}（≥${trimNum(it.threshold)}%）"
        } + if (hits.size > 3) " 等" else ""
        notifyText(title, body)
    }

    override fun notifyText(title: String, body: String) {
        if (!canNotify()) return
        ensureChannel()
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        try { manager.notify(System.currentTimeMillis().toInt(), n) } catch (_: SecurityException) { }
    }

    private fun percent(v: Double): String = String.format("%.2f%%", v * 100)
    private fun trimNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else String.format("%.1f", v)

    companion object { private const val CHANNEL_ID = "yield_hit" }
}
