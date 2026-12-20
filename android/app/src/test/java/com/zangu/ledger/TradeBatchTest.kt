package com.zangu.ledger

import com.zangu.ledger.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TradeBatchTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val sale = listOf("证券卖出-示例股份 56.000 5,592.20", "卖 12-05 14:23 100 7.80")
    private val buy = listOf("证券买入-示例股份 53.600 -10,725.00", "买 12-02 10:02 200 5.00")
    private val rows = TradeSlipParser.parseBatch(sale + buy, today).slips.map { it.copy(code = "601234") }
    private val review = TradeReview(emptyList(), emptyList(), emptySet())

    @Test fun descendingOrderAndBalance() {
        val checked = review.check(rows, emptyMap(), today)
        assertEquals(listOf(1, 0), checked.map { it.index })
        assertTrue(checked.all { it.selected })
        assertEquals(200.0, checked.last().before, 0.0)
    }

    @Test fun missingRowDoesNotStealNextTrade() {
        val batch = TradeSlipParser.parseBatch(buy.take(1) + sale + listOf("明细 买入 卖出") + buy, today)
        assertEquals(2, batch.slips.size)
        assertTrue(batch.slips.first().sell)
        assertEquals(1, batch.unread.size)
    }

    @Test fun orphanDetailWarning() {
        val batch = TradeSlipParser.parseBatch(sale.drop(1) + buy, today)
        assertEquals(1, batch.unread.size)
        assertEquals(1, batch.slips.size)
    }

    @Test fun missingBuyBlocksDependentSale() {
        val checked = review.check(rows, mapOf(1 to false, 0 to true), today)
        assertFalse(checked.first().selected)
        assertNotNull(checked.last().problem)
    }

    @Test fun cumulativeOverSelling() {
        val extra = rows[0].copy(time = "14:24")
        val last = rows[0].copy(time = "14:25")
        val checked = review.check(rows + extra + last, mapOf(2 to true, 3 to true), today)
        assertEquals(0.0, checked.last().before, 0.0)
        assertNotNull(checked.last().problem)
    }

    @Test fun repeatedWithinImage() {
        val checked = review.check(listOf(rows[1], rows[1]), emptyMap(), today)
        assertTrue(checked[0].selected)
        assertTrue(checked[1].duplicate)
        assertFalse(checked[1].selected)
    }

    @Test fun alreadyRecorded() {
        val known = TradeKey("601234", "2026-12-02", "buy", 53.6, 200.0)
        val checked = TradeReview(emptyList(), emptyList(), setOf(known)).check(rows, emptyMap(), today)
        assertTrue(checked.first().duplicate)
        assertTrue(checked.none { it.selected })
    }

    @Test fun separatePositions() {
        val other = rows[0].copy(name = "长江电力", code = "600900")
        val checked = review.check(listOf(rows[1], other), emptyMap(), today)
        assertEquals(0.0, checked.last().before, 0.0)
        assertFalse(checked.last().selected)
    }

    @Test fun amountsAndUnknownCodes() {
        val input = listOf(rows[1].copy(code = null), rows[1].copy(fee = "8.00"), rows[1])
        val checked = review.check(input, emptyMap(), today)
        assertEquals(listOf(false, false, true), checked.map { it.selected })
        assertFalse(checked[1].reconciled)
    }

    @Test fun sameDayTimesIncludingSeconds() {
        val day = rows[0].date
        val orders = listOf("14:21:58","9:05","14:21:05").map { rows[1].copy(date = day, time = it) }
        assertEquals(listOf(1, 2, 0), review.check(orders, emptyMap(), today).map { it.index })
    }
}
