package com.zangu.ledger

import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.calc.Fee
import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.Lot
import com.zangu.ledger.domain.model.Quote
import com.zangu.ledger.domain.model.WatchItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * S2 验收：计算口径与网页版一致（红利税分档、股息率、目标进度、阈值命中）。
 */
class CalcTest {

    private val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val today = ymd.parse("2026-12-09")!!

    private fun item(code: String = "601398", shares: Double = 20000.0, cost: Double = 5.6,
                     lots: List<Lot> = emptyList(), addYield: Double = 5.0, target: Double = 50000.0) =
        LedgerItem("i1", code, 1, "工商银行", shares, cost, null, target, 500.0, "", "2024-03-15",
            1, addYield, lots)

    private fun div(code: String = "601398", perShare: Double = 0.306, pay: String = "2026-07-10",
                    net: Double = 5508.0) =
        Dividend("d1", code, "工商银行", pay, pay, perShare, 20000.0, 10.0, net)

    @Test
    fun `红利税按持有天数分档`() {
        assertEquals(0.20, Calc.taxRateByDays(10), 0.0001)
        assertEquals(0.10, Calc.taxRateByDays(200), 0.0001)
        assertEquals(0.0, Calc.taxRateByDays(400), 0.0001)
    }

    @Test
    fun `超一年的批次免税系数为1`() {
        val it = item(lots = listOf(Lot("2024-03-15", 20000.0)))   // 持有 >1 年
        assertEquals(1.0, Calc.afterTaxFactor(it, today), 0.0001)
    }

    @Test
    fun `一个月内买入的批次扣20%`() {
        val it = item(lots = listOf(Lot("2026-11-20", 20000.0)))   // 约 19 天
        assertEquals(0.80, Calc.afterTaxFactor(it, today), 0.0001)
    }

    @Test
    fun `现价股息率与成本股息率`() {
        val it = item()
        val s = Calc.stats(it, Quote("601398", 9.05, 9.0, 0.5, "工商银行", "2026-12-09"),
            listOf(div()), emptyList(), today)
        assertEquals(0.306, s.dps, 0.0001)
        assertEquals("成本股息率 = 0.306 / 5.6", 0.306 / 5.6, s.yieldOnCost!!, 0.0001)
        assertEquals("现价股息率 = 0.306 / 9.05", 0.306 / 9.05, s.yieldOnPrice!!, 0.0001)
        assertEquals(9.05 * 20000, s.marketValue, 0.01)
    }

    @Test
    fun `行情缺失时按成本价兜底`() {
        val s = Calc.stats(item(), null, listOf(div()), emptyList(), today)
        assertEquals(5.6, s.price, 0.0001)
        assertEquals("按成本", s.priceSource)
        assertNull(s.chgPct)
    }

    @Test
    fun `目标进度封顶为1`() {
        val s = Calc.stats(item(shares = 60000.0, target = 50000.0), null, emptyList(), emptyList(), today)
        assertEquals(1.0, s.progress!!, 0.0001)
    }

    @Test
    fun `阈值命中含观望股`() {
        val items = listOf(item(addYield = 3.0))
        val watch = listOf(WatchItem("w1", "601006", 1, "大秦铁路", 3.0, "", 4.77))
        val quotes = mapOf("601398" to Quote("601398", 9.05, 9.0, 0.5, "工商银行", null))
        val hist = mapOf("601006" to listOf(Dividend("h", "601006", "大秦铁路", "2026-03-01", "2026-03-01", 0.22, 0.0, 0.0, 0.0)))
        val hits = Calc.yieldHits(items, watch, quotes, listOf(div()), hist, today)
        assertEquals(2, hits.size)
        // 按「超出阈值的幅度」降序：601006(4.61%≥3%) 超出更多，应排第一
        assertEquals("601006", hits.first().code)
        assertEquals(true, hits.first { it.code == "601006" }.isWatch)
        assertEquals("601398", hits.last().code)
    }

    @Test
    fun `未设阈值不触发提醒`() {
        val hits = Calc.yieldHits(listOf(item(addYield = 0.0)), emptyList(),
            emptyMap(), listOf(div()), emptyMap(), today)
        assertEquals(0, hits.size)
    }
}

/**
 * 买卖手续费口径（用户 2026-12-10 要求）：
 * 买入手续费计入成本；卖出已实现盈亏要扣手续费。
 */
class TradeFeeTest {

    @Test
    fun `买入手续费计入成本`() {
        val c = Calc.costAfterBuy(200.0, 52.38195, 58.0, 100.0, 5.0)
        val expected = (52.38195 * 200 + 58.0 * 100 + 5.0) / 300
        assertEquals(expected, c, 1e-9)
        val noFee = Calc.costAfterBuy(200.0, 52.38195, 58.0, 100.0, 0.0)
        assertTrue(c > noFee)
    }

    @Test
    fun `卖出已实现盈亏扣手续费`() {
        val r = Calc.realizedPnl(58.0, 100.0, 12.18, 54.2546333)
        assertEquals(5800.0 - 12.18 - 5425.46333, r, 1e-6)
        val noFee = Calc.realizedPnl(58.0, 100.0, 0.0, 54.2546333)
        assertEquals(noFee - 12.18, r, 1e-9)
    }

    @Test
    fun `股票费用_买入只收佣金和过户费_卖出加印花税`() {
        // 1 万元股票：佣金按最低 5 + 过户 0.1
        val buy = Fee.estimate(10000.0, isSell = false, isEtf = false)
        assertEquals(5.1, buy, 0.01)
        // 卖出再加千 1 印花税 10 元
        val sell = Fee.estimate(10000.0, isSell = true, isEtf = false)
        assertEquals(15.1, sell, 0.01)
        assertTrue(sell > buy)
    }

    @Test
    fun `ETF费用只有佣金_免印花税过户费`() {
        // 10 万元 ETF：佣金万 0.5 = 5 元，正好踩到最低 5 元
        val buy = Fee.estimate(100000.0, isSell = false, isEtf = true)
        val sell = Fee.estimate(100000.0, isSell = true, isEtf = true)
        assertEquals(5.0, buy, 0.01)
        assertEquals(buy, sell, 1e-9)      // ETF 卖出同样只收佣金
    }

    @Test
    fun `大额股票佣金按万分之零点八四一`() {
        // 100 万股票买入：佣金 84.1 + 过户 10.0（成交额十万分之一）
        val buy = Fee.estimate(1_000_000.0, isSell = false, isEtf = false)
        assertEquals(94.1, buy, 0.05)
    }

    @Test
    fun `小额成交按最低佣金5元`() {
        assertEquals(5.0 + 0.001, Fee.estimate(1000.0, isSell = false, isEtf = false), 0.01)
        assertEquals(5.0, Fee.estimate(1000.0, isSell = false, isEtf = true), 0.01)
    }

    @Test
    fun `ETF代码识别`() {
        assertTrue(Fee.isEtf("510880"))
        assertTrue(Fee.isEtf("159915"))
        assertTrue(Fee.isEtf("512700"))
        assertTrue(!Fee.isEtf("601318"))
        assertTrue(!Fee.isEtf("000333"))
    }
}
