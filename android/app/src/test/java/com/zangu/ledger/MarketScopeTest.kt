package com.zangu.ledger

import com.zangu.ledger.data.remote.StockSearch
import com.zangu.ledger.domain.model.*
import com.zangu.ledger.domain.notify.*
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class MarketScopeTest {
    @Test fun skipAmbiguousCurrencies() {
        val foreign = com.zangu.ledger.data.remote.ForeignDividends()
        assertNull(foreign.perShare(Exchange.HK, "每股派人民币2.51元"))
        assertNull(foreign.perShare(Exchange.US, "每10股派2.7美元"))
        assertEquals(2.9003, foreign.perShare(Exchange.HK, "每股派人民币2.51元(相当于港币2.9003元)")!!, 0.0)
        assertEquals(0.27, foreign.perShare(Exchange.US, "每1股派0.27美元股息")!!, 0.0)
    }

    @Test fun exactSearchStaysInSelectedMarket() {
        val body = "us~aapl.oq~苹果~pg~GP^hk~00700~腾讯控股~txkg~GP^sh~601318~中国平安~zgpa~GP-A"
        assertEquals("AAPL", StockSearch.parse(body, Exchange.US).single().code)
        assertEquals("00700", StockSearch.parse(body, Exchange.HK).single().code)
        assertEquals("601318", StockSearch.parse(body, Exchange.CN).single().code)
        assertEquals("BRK.B", Exchange.US.normalize("brk-b"))
        assertEquals("00700", Exchange.HK.normalize("700"))
    }

    @Test fun screenshotReviewAcceptsForeignTradesOnlyInTheirMarket() {
        val today = LocalDate.parse("2026-12-16")
        val slip = TradeSlipParser.parse(listOf("证券买入-苹果(AAPL) 200.00 -100.25", "买 12-02 10:03 0.5 0.25"), today)
        val hk = TradeSlipParser.parse(listOf("证券买入-腾讯控股(00700) 500.00 -50025.00", "买 12-02 10:03 100 25.00"), today)
        fun check(board: Exchange, row: TradeSlip) =
            TradeReview(emptyList(), emptyList(), emptySet(), board).check(listOf(row), emptyMap(), today).single()
        assertTrue(check(Exchange.US, slip).selected)
        assertEquals("AAPL", check(Exchange.US, slip).trade.code)
        assertEquals(0.5, check(Exchange.US, slip).trade.qty, 0.0)
        assertFalse(check(Exchange.CN, slip).selected)
        assertFalse(check(Exchange.US, hk).selected)
        assertEquals(116, check(Exchange.HK, hk).trade.market)
        assertTrue(check(Exchange.HK, hk).selected)
    }

    @Test fun overnightAlertsAreOptInAndDeduplicateByNewYorkDate() {
        val before = Instant.parse("2026-12-16T15:59:59Z")
        val after = before.plusSeconds(10)
        val ticker = "AAPL"
        val q = Quote(ticker, 100.0, null, null, null, "2026-12-16", before.toEpochMilli())
        val watch = listOf(WatchItem("w1", ticker, 105, "苹果", 1.0, "", null))
        val d = Dividend("d1", ticker, "苹果", "2026-11-01", "2026-11-06", 2.0, 1.0, 0.0, 2.0)
        fun groups(t: Instant, enable: Boolean, sent: Set<AlertKey> = emptySet()) =
            ReminderPolicy.groups(AlertOptions(usSession = enable), t, emptyList(), watch, mapOf(ticker to q),
                listOf(d), emptyMap(), sent)
        assertTrue(groups(before, false).isEmpty())
        val key = groups(before, true).single().events.single().key
        assertEquals("2026-12-16", key.date)
        assertEquals(key, groups(after, true).single().events.single().key)
        assertTrue(groups(after, true, setOf(key)).isEmpty())
    }
}
