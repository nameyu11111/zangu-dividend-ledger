package com.zangu.ledger

import com.zangu.ledger.domain.model.TradeSlipParser
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TradeSlipTest {
    private val today = LocalDate.of(2026, 12, 13)
    private val buy = listOf("证券买入-示例股份 53.600 -10,725.00", "12-02 10:02 200 5.00", "明细 买入 卖出 条件单。 看行情")
    private fun parse(vararg rows: String) = TradeSlipParser.parse(rows.toList(), today)

    @Test fun stockPurchase() {
        val r = TradeSlipParser.parse(buy, today)
        assertEquals("示例股份", r.name)
        assertNull(r.code)
        assertFalse(r.sell)
        assertEquals("53.600", r.price)
        assertEquals("200", r.quantity)
        assertEquals("5.00", r.fee)
        assertEquals("2026-12-02", r.date.toString())
        assertEquals("10:02", r.time)
        assertTrue(r.inferredYear)
        assertTrue(r.matchesAmount(53.6 * 200 + 5))
        assertFalse(r.matchesAmount(10725.01))
    }

    @Test fun saleWithCodeAndYear() {
        val r = parse("股票卖出－示例股份（601234） 56.000 ＋5，592.20", "卖 2025/12/05 11：06：21 100 7.80")
        assertTrue(r.sell)
        assertEquals("601234", r.code)
        assertEquals("示例股份", r.name)
        assertEquals("2025-12-05", r.date.toString())
        assertFalse(r.inferredYear)
        assertTrue(r.matchesAmount(56.0 * 100 - 7.8))
    }

    @Test fun previousDecember() {
        val r = TradeSlipParser.parse(buy, LocalDate.of(2027, 1, 5))
        assertEquals("2026-12-02", r.date.toString())
    }

    @Test fun thousandSeparators() {
        val r = parse("证券买入 - 长江电力 20.000 −20,005.00", "买 12-10 09:33 1,000 5.00")
        assertEquals("1000", r.quantity)
        assertEquals(20005.0, r.net, 0.0)
    }

    @Test fun mismatch() {
        val r = parse(buy[0], "12-02 10:02 200 6.00")
        assertFalse(r.matchesAmount(r.price.toDouble() * r.quantity.toDouble() + r.fee.toDouble()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun noTrade() { parse("明细 买入 卖出 条件单 看行情") }

    @Test(expected = IllegalArgumentException::class)
    fun multipleTrades() { TradeSlipParser.parse(buy + buy, today) }

    @Test(expected = IllegalArgumentException::class)
    fun conflictingDirection() { parse(buy[0], "卖 12-02 10:02 200 5.00") }

    @Test(expected = IllegalArgumentException::class)
    fun conflictingSign() { parse(buy[0].replace("买入", "卖出"), buy[1]) }

    @Test(expected = IllegalArgumentException::class)
    fun missingFee() { parse(buy[0], "12-02 10:02 200") }

    @Test(expected = IllegalArgumentException::class)
    fun impossibleDate() { parse(buy[0], "02-30 10:02 200 5.00") }
}
