package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.notify.AlertDelivery
import com.zangu.ledger.domain.notify.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AlertDeliveryTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),
        AppDatabase::class.java).build()
    private val sender = object : Notifier {
        var permission = true
        var accepted = true
        var calls = 0
        override fun canNotify() = permission
        override fun post(group: AlertGroup, hideDetails: Boolean): Boolean {
            calls++
            return accepted
        }
        override fun test() = false
        override fun cancelAlerts() = Unit
    }
    private val delivery = AlertDelivery(db.notifyLogDao(), sender)
    private val day = "2026-12-16"
    private val group = AlertGroup(false, listOf("601318", "600900").map {
        AlertEvent(AlertKey(it, day), it, 0.05, "5%")
    })
    private suspend fun dispatch(settings: AlertOptions = AlertOptions()) =
        delivery.dispatch(listOf(group), day, 1L) { settings }

    @After fun close() = db.close()

    @Test fun concurrentForegroundAndJobNotifyOnce() = runBlocking {
        val total = List(8) { async(Dispatchers.Default) { dispatch() } }.awaitAll().sum()
        assertEquals(2, total)
        assertEquals(1, sender.calls)
        assertEquals(2, db.notifyLogDao().byDate(day).size)
        // 进程重建后依然使用已有的去重键。
        assertEquals(0, AlertDelivery(db.notifyLogDao(), sender).dispatch(listOf(group), day, 2L) { AlertOptions() })
    }

    @Test fun disabledBlockedOrFailedDoesNotSpendKey() = runBlocking {
        assertEquals(0, dispatch(AlertOptions(enabled = false)))
        sender.permission = false
        assertEquals(0, dispatch())
        assertEquals(0, sender.calls)
        sender.permission = true
        sender.accepted = false
        assertEquals(0, dispatch())
        assertTrue(db.notifyLogDao().byDate(day).isEmpty())
        sender.accepted = true
        assertEquals(2, dispatch())
        assertEquals(0, dispatch())
    }
}
