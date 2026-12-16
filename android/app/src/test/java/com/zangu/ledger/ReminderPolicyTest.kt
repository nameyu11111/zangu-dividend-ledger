package com.zangu.ledger

import com.zangu.ledger.domain.model.*
import com.zangu.ledger.domain.notify.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ReminderPolicyTest {
    // 2026-12-16 周三 10:00，上海时区
    private val time = Instant.parse("2026-12-16T02:00:00Z")
    private val options = AlertOptions()
    private val holding = LedgerItem("a", "601318", 1, "中国平安", 200.0, 50.0, 49.0, 500.0, 100.0,
        "", "2023-01-01", 1, 4.0, listOf(Lot("2023-01-01", 200.0)))
    private val div = Dividend("a", "601318", "中国平安", "2025-12-20", "2025-12-20", 2.5, 200.0, 0.0, 500.0)
    private val quote = Quote("601318", 55.0, 55.0, 0.0, null, "2026-12-16", time.toEpochMilli())
    private fun check(config: AlertOptions = options, at: Instant = time, item: LedgerItem = holding,
                      price: Quote? = quote, sent: Set<AlertKey> = emptySet(), booked: List<Dividend> = listOf(div)) =
        ReminderPolicy.groups(config, at, listOf(item), emptyList(),
            if (price != null) mapOf(item.code to price) else emptyMap(), booked, emptyMap(), sent)

    @Test fun alertIdentityAndPrecision() {
        val groups = check()
        assertEquals(2, groups.size)
        assertEquals(AlertKey("601318", "2026-12-16"), groups.first().events.single().key)
        assertEquals(AlertKey("div:601318", "2026-12-20"), groups.last().events.single().key)
        assertTrue(groups.last().body.contains("推算"))
        assertTrue(check(sent = groups.flatMap { it.events }.mapTo(hashSetOf()) { it.key }).isEmpty())
    }

    @Test fun quietHoursAndWeekends() {
        assertTrue(check(at = Instant.parse("2026-12-16T12:00:00Z")).isEmpty())
        assertFalse(ReminderPolicy.quiet(Instant.parse("2026-12-16T01:00:00Z")))
        assertTrue(ReminderPolicy.quiet(Instant.parse("2026-12-16T00:59:59Z")))
        val weekend = Instant.parse("2026-12-19T02:00:00Z")
        val result = check(at = weekend, price = quote.copy(date = "2026-12-19", tradeTime = weekend.toEpochMilli()))
        assertTrue(result.single().forecast)
    }

    @Test fun noSyntheticOrStaleMarketNotifications() {
        listOf(null, quote.copy(price = 0.0), quote.copy(date = "2026-12-15"),
            quote.copy(tradeTime = 0), quote.copy(tradeTime = time.minusSeconds(4800).toEpochMilli()),
            quote.copy(tradeTime = time.plusSeconds(600).toEpochMilli())).forEach {
            assertTrue(check(price = it).single().forecast)
        }
    }

    @Test fun settingsAndLeadTime() {
        assertTrue(check(options.copy(enabled = false)).isEmpty())
        assertTrue(check(options.copy(yields = false, dividends = false)).isEmpty())
        assertFalse(check(options.copy(leadDays = 3)).single().forecast)
        assertFalse(check(options.copy(dividends = false)).single().forecast)
        assertTrue(check(options.copy(yields = false)).single().forecast)
    }

    @Test fun closedHoldingsAndBookedDividends() {
        assertTrue(check(item = holding.copy(shares = 0.0)).isEmpty())
        val booked = div.copy(id = "b", exDate = "2026-12-20", payDate = "2026-12-20")
        assertTrue(check(booked = listOf(div, booked)).none { it.forecast })
    }

    @Test fun watchlistAlsoUsesFreshQuotes() {
        val watch = WatchItem("w", holding.code, 1, holding.name, 4.0, "", 50.0)
        fun checkWatch(quotes: Map<String, Quote>) = ReminderPolicy.groups(options, time,
            emptyList(), listOf(watch), quotes, listOf(div), emptyMap(), emptySet())
        assertTrue(checkWatch(emptyMap()).isEmpty())
        assertEquals(holding.name, checkWatch(mapOf(holding.code to quote)).single().events.single().name)
    }
}
