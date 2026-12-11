package com.zangu.ledger

import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.Lot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 逐笔派息预估：口径对齐网页版 forecast / nextYearData / afterTaxDiv / taxBuckets。
 * 固定「今天」= 2026-12-09，所有断言不随真实日期漂移。
 */
class ForecastTest {

    private val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val today = ymd.parse("2026-12-09")!!

    private fun item(shares: Double = 20000.0, lots: List<Lot> = emptyList()) =
        LedgerItem("i1", "601398", 1, "工商银行", shares, 5.6, null, 50000.0, 500.0, "",
            "2023-05-01", 1, 5.0, lots)

    private fun hist(vararg rows: Pair<String, Double>) =
        rows.map { (ex, per) -> Dividend("h_$ex", "601398", "601398", ex, ex, per, 0.0, 0.0, 0.0, "hist") }

    @Test
    fun `没有派息史就推不出来`() {
        assertTrue(Calc.forecast(item(), emptyList(), emptyList(), today).isEmpty())
    }

    @Test
    fun `每年派一次_明年落在同一个日期`() {
        val h = hist("2024-07-10" to 0.3060, "2025-07-10" to 0.3064, "2026-07-10" to 0.3064)
        val evs = Calc.forecast(item(), emptyList(), h, today)
        assertEquals(1, evs.size)
        assertEquals("2027-07-10", evs[0].date)
        assertEquals(0.3064, evs[0].perShare, 1e-9)
        assertEquals(0.3064 * 20000, evs[0].gross, 1e-6)
    }

    @Test
    fun `取记录最全的那一年当派息模式`() {
        // 2025 年派了两次，其余年份各一次 → 模式取 2025，明年也是两笔，按日期升序
        val h = hist(
            "2024-07-10" to 0.15, "2025-01-07" to 0.1434, "2025-07-10" to 0.1630,
            "2026-07-10" to 0.1630
        )
        val evs = Calc.forecast(item(), emptyList(), h, today)
        assertEquals(listOf("2027-01-07", "2027-07-10"), evs.map { it.date })
        assertEquals(0.1434, evs[0].perShare, 1e-9)
        assertEquals(0.1630, evs[1].perShare, 1e-9)
    }

    @Test
    fun `记录数打平时取较新的年份`() {
        val h = hist("2024-06-20" to 0.30, "2025-06-25" to 0.31)
        val evs = Calc.forecast(item(), emptyList(), h, today)
        assertEquals(listOf("2027-06-25"), evs.map { it.date })
    }

    @Test
    fun `同月多笔只算一次且取较晚那笔`() {
        // 2025-07 有中期 + 年终两次 → 合成 7 月一笔，取 07-25 的金额
        val h = hist("2025-07-03" to 0.10, "2025-07-25" to 0.20, "2024-07-25" to 0.20)
        val evs = Calc.forecast(item(), emptyList(), h, today)
        assertEquals(listOf("2027-07-25"), evs.map { it.date })
        assertEquals(0.20, evs[0].perShare, 1e-9)
    }

    @Test
    fun `今年已过的不推_只留今天及以后`() {
        val h = hist("2025-07-10" to 0.30)
        val evs = Calc.forecast(item(), emptyList(), h, today)
        assertTrue(evs.none { it.date.startsWith("2026-") })
        assertTrue(evs.all { it.date >= "2026-12-09" })
    }

    @Test
    fun `派息日当天按各批次持有天数扣税`() {
        // 2026-11-20 这批到 2027-07-10 持有 232 天 → 10%；另两批超 1 年 → 免税
        val it = item(lots = listOf(
            Lot("2026-11-20", 5000.0), Lot("2025-01-15", 6000.0), Lot("2023-05-01", 9000.0)
        ))
        val h = hist("2025-07-10" to 0.3064, "2026-07-10" to 0.3064)
        val e = Calc.forecast(it, emptyList(), h, today).single()
        assertEquals(5000.0, e.buckets.mid, 1e-9)
        assertEquals(15000.0, e.buckets.long, 1e-9)
        assertEquals(0.0, e.buckets.short, 1e-9)
        assertEquals(0.3064 * (5000 * 0.9 + 6000 + 9000), e.net, 1e-6)
        assertEquals(0.3064 * 5000 * 0.1, e.tax, 1e-6)
    }

    @Test
    fun `没有批次时按全部免税算`() {
        val h = hist("2025-07-10" to 0.3064)
        val e = Calc.forecast(item(), emptyList(), h, today).single()
        assertEquals(e.gross, e.net, 1e-9)
    }

    @Test
    fun `派息史为空时退回用自己记的分红`() {
        val mine = listOf(Dividend("d1", "601398", "工商银行", "2026-07-10", "2026-07-15", 0.3064, 20000.0, 10.0, 5515.2))
        val evs = Calc.forecast(item(), mine, emptyList(), today)
        assertEquals(listOf("2027-07-10"), evs.map { it.date })
    }

    @Test
    fun `按年取数_只留落在那一年的`() {
        val h = hist("2025-01-07" to 0.1434, "2025-07-10" to 0.1630, "2026-01-07" to 0.1434)
        // 12 月了：今年没有剩余派息；明年两笔
        assertTrue(Calc.forecastInYear(item(), emptyList(), h, 2026, today).isEmpty())
        assertEquals(2, Calc.forecastInYear(item(), emptyList(), h, 2027, today).size)
    }

    @Test
    fun `最多只推 12 笔`() {
        val h = hist("2025-01-05" to 0.05, "2025-04-05" to 0.05, "2025-07-05" to 0.05, "2025-10-05" to 0.05)
        val end = ymd.parse("2030-12-31")!!
        val evs = Calc.forecast(item(), emptyList(), h, today, end)
        assertEquals(12, evs.size)
    }

    @Test
    fun `税后系数与税档口径一致`() {
        val it = item(lots = listOf(Lot("2026-11-20", 5000.0), Lot("2023-05-01", 15000.0)))
        val b = Calc.taxBuckets(it, today)
        assertEquals(5000.0, b.short, 1e-9)
        assertEquals(15000.0, b.long, 1e-9)
        assertEquals(1.0 - 5000 * 0.20 / 20000, Calc.afterTaxFactor(it, today), 1e-9)
    }

    @Test
    fun `日期校验`() {
        assertTrue(Calc.isValidDate("2026-07-10"))
        assertFalse(Calc.isValidDate("2026-02-30"))
        assertFalse(Calc.isValidDate("2026/7/10"))
        assertFalse(Calc.isValidDate(""))
    }
}
