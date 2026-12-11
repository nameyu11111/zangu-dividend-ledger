package com.zangu.ledger

import com.zangu.ledger.domain.calc.MarketHours
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** 自动刷新必须在 A 股交易时段内触发（Asia/Shanghai）。 */
class MarketHoursTest {

    @Test
    fun morningAndAfternoonAreTrading() {
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-11T01:30:00Z"))) // 09:30
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-11T03:30:00Z"))) // 11:30
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-11T05:00:00Z"))) // 13:00
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-11T07:00:00Z"))) // 15:00
    }

    @Test
    fun lunchBreakAndAfterCloseAreClosed() {
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-11T03:31:00Z"))) // 11:31
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-11T04:59:00Z"))) // 12:59
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-11T07:01:00Z"))) // 15:01
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-11T00:59:00Z"))) // 08:59
    }

    @Test
    fun weekendIsClosed() {
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-12T02:00:00Z"))) // 周六 10:00
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-13T06:00:00Z"))) // 周日 14:00
    }
}
