package com.zangu.ledger

import com.zangu.ledger.data.remote.TencentMarket
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Quote
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class QuoteFreshnessTest {
    private fun line(symbol: String, code: String, date: String): String {
        val f = MutableList(36) { "" }
        f[1] = "名称"; f[2] = code; f[3] = "12.34"; f[4] = "12.00"; f[30] = date; f[32] = "2.83"
        return "v_$symbol=\"${f.joinToString("~")}\";\n"
    }
    @Test fun timeAndPricesAreLocalToExchange() {
        val result = TencentMarket().parse(
            line("sh601318", "601318", "20261216100203") +
            line("hk00700", "00700", "2026/12/16 10:02:03") +
            line("usAAPL", "AAPL.OQ", "2026-12-16 10:02:03") +
            line("usBRK.B", "BRK.B.N", "2026-07-16 10:02:03"),
            listOf("601318" to 1, "00700" to 116, "AAPL" to 105, "BRK.B" to 105))
        assertEquals(4, result.size)
        assertEquals(Instant.parse("2026-12-16T02:02:03Z").toEpochMilli(), result["601318"]!!.tradeTime)
        assertEquals(result["601318"]!!.tradeTime, result["00700"]!!.tradeTime)
        assertEquals(Instant.parse("2026-12-16T15:02:03Z").toEpochMilli(), result["AAPL"]!!.tradeTime)
        assertEquals(Instant.parse("2026-07-16T14:02:03Z").toEpochMilli(), result["BRK.B"]!!.tradeTime)
    }
    @Test fun missingOrWrongCodesAndImpossibleDatesDoNotLeak() {
        assertTrue(TencentMarket().parse(line("sh601318","000001","20261216100203"), listOf("601318" to 1)).isEmpty())
        assertTrue(TencentMarket().parse(line("hk00700","00700","2026/13/88 10:00:00"), listOf("00700" to 116)).isEmpty())
    }
    @Test fun needsFallbackIfStaleOrFuture() {
        val now = Instant.parse("2026-12-16T02:03:00Z")
        val quote = Quote("601318", 55.0, 54.0, null, null, "2026-12-16", now.toEpochMilli())
        assertTrue(MarketHours.timely(quote, now))
        assertFalse(MarketHours.timely(quote.copy(tradeTime = now.minusSeconds(125).toEpochMilli()), now))
        assertFalse(MarketHours.valid(quote.copy(tradeTime = now.plusSeconds(125).toEpochMilli()), now))
        assertFalse(MarketHours.valid(quote.copy(price = Double.NaN), now))
    }
    @Test fun sessionsAndDst() {
        val morning = Instant.parse("2026-12-16T03:48:00Z")
        assertTrue(MarketHours.isTrading(morning, Exchange.HK))
        assertFalse(MarketHours.isTrading(morning, Exchange.CN))
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-16T04:20:00Z"), Exchange.HK))
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-16T08:08:00Z"), Exchange.HK))
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-16T13:30:00Z"), Exchange.US))
        assertTrue(MarketHours.isTrading(Instant.parse("2026-07-16T13:30:00Z"), Exchange.US))
        assertTrue(MarketHours.isTrading(Instant.parse("2026-12-16T20:40:00Z"), Exchange.US))
        assertFalse(MarketHours.isTrading(Instant.parse("2026-12-19T20:40:00Z"), Exchange.US))
    }
}
