package com.zangu.ledger.domain.calc

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * A 股自动刷新时段判断。
 *
 * 只用于「定时静默刷新」；用户手动点刷新不受限制。
 * 当前不接节假日日历：工作日遇节假日仍可能多抓几次，但不会影响数据正确性。
 */
object MarketHours {
    private val ZONE = ZoneId.of("Asia/Shanghai")
    private val MORNING_START = LocalTime.of(9, 30)
    private val MORNING_END = LocalTime.of(11, 31)
    private val AFTERNOON_START = LocalTime.of(13, 0)
    private val AFTERNOON_END = LocalTime.of(15, 1)

    fun isTrading(now: Instant = Instant.now()): Boolean {
        val zoned = now.atZone(ZONE)
        if (zoned.dayOfWeek == DayOfWeek.SATURDAY || zoned.dayOfWeek == DayOfWeek.SUNDAY) return false
        val t = zoned.toLocalTime()
        val morning = !t.isBefore(MORNING_START) && t.isBefore(MORNING_END)
        val afternoon = !t.isBefore(AFTERNOON_START) && t.isBefore(AFTERNOON_END)
        return morning || afternoon
    }
}
