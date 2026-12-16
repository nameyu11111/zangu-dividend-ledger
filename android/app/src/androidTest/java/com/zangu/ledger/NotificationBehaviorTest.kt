package com.zangu.ledger

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.notify.LocalNotifier
import com.zangu.ledger.domain.notify.AlertEvent
import com.zangu.ledger.domain.notify.AlertGroup
import com.zangu.ledger.domain.notify.AlertKey
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 仅在已授权的独立测试包上验证系统实际收到的通知，不触碰正式账本的通知栏。 */
class NotificationBehaviorTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private fun Notification.contents(): String = listOf(Notification.EXTRA_TITLE,
        Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT).joinToString(" ") { extras.getCharSequence(it).toString() }

    private fun read(title: String): Notification {
        repeat(50) {
            manager.activeNotifications.firstOrNull {
                it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title
            }?.let { return it.notification }
            SystemClock.sleep(60)
        }
        throw AssertionError("Missing notification for " + title)
    }

    @Test fun lockscreenAndPrivacyModeRedactRealSystemPayload() {
        assumeTrue(app.packageName.endsWith(".ocrtest"))
        val notifier = LocalNotifier(app)
        assumeTrue(notifier.canNotify())
        val event = AlertEvent(AlertKey("601318", "2026-12-16"), "测试标的", .0525, "5.25%")
        val group = AlertGroup(false, listOf(event))
        try {
            assertTrue(notifier.post(group, true))
            val hidden = read("攒股收息 · 新提醒")
            assertFalse(hidden.contents().contains(event.name))
            assertFalse(hidden.contents().contains(event.detail))
            assertFalse(hidden.contents().contains(event.key.code))
            assertNotNull(hidden.contentIntent)
            assertTrue(hidden.flags and Notification.FLAG_AUTO_CANCEL != 0)
            assertTrue(notifier.post(group, false))
            val visible = read(group.title)
            assertTrue(visible.contents().contains(event.name))
            assertTrue(visible.contents().contains(event.detail))
            assertEquals(Notification.VISIBILITY_PRIVATE, visible.visibility)
            assertNotNull(visible.publicVersion)
            assertFalse(visible.publicVersion.contents().contains(event.name))
            assertFalse(visible.publicVersion.contents().contains(event.detail))
            assertTrue(notifier.test())
            val test = read("攒股收息 · 测试通知")
            assertNotEquals(test.contentIntent, visible.contentIntent)
        } finally {
            notifier.cancelAlerts()
        }
    }
}
