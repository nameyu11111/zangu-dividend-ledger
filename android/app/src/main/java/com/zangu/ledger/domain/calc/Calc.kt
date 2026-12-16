package com.zangu.ledger.domain.calc

import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.ForecastEvent
import com.zangu.ledger.domain.model.UpcomingDividend
import com.zangu.ledger.domain.model.ItemStats
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.Quote
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.TaxBuckets
import com.zangu.ledger.domain.model.Totals
import com.zangu.ledger.domain.model.WatchItem
import com.zangu.ledger.domain.model.YieldHit
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * 全部计算逻辑：**纯函数**，不碰 Android API、不碰 IO。
 * 口径必须与网页版 v1.64 一致（对照 SOP 第四节第 4 条）。
 */
object Calc {

    // UI 与后台提醒会并发计算；SimpleDateFormat 不能跨线程共用。
    private val formats = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    private val YMD get() = requireNotNull(formats.get())

    fun daysBetween(from: String, to: Date = Date()): Int? {
        val d = runCatching { YMD.parse(from) }.getOrNull() ?: return null
        val ms = to.time - d.time
        return (ms / 86_400_000.0).toInt()
    }

    /** 红利税分档：≤1 月 20%、1 月~1 年 10%、超 1 年免征（与网页版一致） */
    fun taxRateByDays(days: Int): Double = when {
        days <= 30 -> 0.20
        days <= 365 -> 0.10
        else -> 0.0
    }

    /** 按「参照日」把各批次股数归到三个税档（对齐网页版 taxBuckets） */
    fun taxBuckets(item: LedgerItem, at: Date = Date()): TaxBuckets {
        var shortQty = 0.0; var midQty = 0.0; var longQty = 0.0
        item.lots.forEach { lot ->
            val d = daysBetween(lot.date, at) ?: 0
            when {
                d <= 30 -> shortQty += lot.qty
                d <= 365 -> midQty += lot.qty
                else -> longQty += lot.qty
            }
        }
        return TaxBuckets(shortQty, midQty, longQty)
    }

    /** 按各批次持有天数加权，得到该标的的综合税后系数（1 - 平均税率） */
    fun afterTaxFactor(item: LedgerItem, at: Date = Date()): Double {
        if (Exchange.from(item.code) != Exchange.CN) return 1.0 - item.estimatedTax.coerceIn(0.0, 100.0) / 100.0
        if (item.lots.isEmpty() || item.shares <= 0) return 1.0
        val b = taxBuckets(item, at)
        val total = b.short + b.mid + b.long
        if (total <= 0) return 1.0
        val taxSum = b.short * 0.20 + b.mid * 0.10
        return 1.0 - taxSum / total
    }

    /**
     * 某一笔派息在「派息日」这一天的税后到手金额（对齐网页版 afterTaxDiv）。
     * 没有批次数据时按全部免税算（与 [afterTaxFactor] 的兜底一致）。
     */
    fun afterTaxDiv(item: LedgerItem, at: Date, perShare: Double): Double {
        if (Exchange.from(item.code) != Exchange.CN) return perShare * item.shares * afterTaxFactor(item, at)
        if (item.lots.isEmpty()) return perShare * item.shares
        val b = taxBuckets(item, at)
        return perShare * (b.short * 0.8 + b.mid * 0.9 + b.long)
    }

    /** 每股年派息：取近 365 天派息之和 */
    fun annualDps(code: String, dividends: List<Dividend>, hist: List<Dividend> = emptyList(), at: Date = Date()): Double {
        val src = if (hist.isNotEmpty()) hist else dividends.filter { it.code == code }
        val from = at.time - 365L * 86_400_000L
        return src.filter { it.code == code }.sumOf { d ->
            val t = runCatching { YMD.parse(d.exDate) }.getOrNull()
            if (t != null && t.time >= from && t.time <= at.time) d.perShare else 0.0
        }
    }

    fun stats(
        item: LedgerItem,
        quote: Quote?,
        dividends: List<Dividend>,
        divHist: List<Dividend> = emptyList(),
        at: Date = Date()
    ): ItemStats {
        val live = quote != null && quote.price > 0
        val price = when {
            live -> quote!!.price
            (item.manualPrice ?: 0.0) > 0 -> item.manualPrice!!
            else -> item.cost
        }
        val src = if (live) "行情" else if ((item.manualPrice ?: 0.0) > 0) "手动" else "按成本"
        val mv = price * item.shares
        val cb = item.cost * item.shares
        val dps = annualDps(item.code, dividends, divHist, at)
        val year = Calendar.getInstance().apply { time = at }.get(Calendar.YEAR).toString()
        val mine = dividends.filter { it.code == item.code }
        val paidYear = mine.filter { it.payDate.startsWith(year) }.sumOf { it.net }
        val paidAll = mine.sumOf { it.net }
        val factor = afterTaxFactor(item, at)
        return ItemStats(
            price = price,
            priceSource = src,
            chgPct = quote?.chgPct,
            marketValue = mv,
            costValue = cb,
            pnl = mv - cb,
            pnlPct = if (cb > 0) (mv - cb) / cb else null,
            dps = dps,
            yieldOnCost = if (item.cost > 0 && (divHist.isNotEmpty() || mine.isNotEmpty())) dps / item.cost else null,
            yieldOnPrice = if (price > 0 && (divHist.isNotEmpty() || mine.isNotEmpty())) dps / price else null,
            paidThisYear = paidYear,
            paidTotal = paidAll,
            holdDays = if (item.startDate.isNotBlank()) daysBetween(item.startDate, at) else null,
            progress = if (item.targetShares > 0) min(1.0, item.shares / item.targetShares) else null,
            annualIncome = dps * item.shares,
            annualIncomeNet = dps * item.shares * factor,
            dayPnl = if (live && (quote?.prevClose ?: 0.0) > 0) (price - quote!!.prevClose!!) * item.shares else null
        )
    }

    fun totals(
        items: List<LedgerItem>,
        quotes: Map<String, Quote>,
        dividends: List<Dividend>,
        divHist: Map<String, List<Dividend>> = emptyMap(),
        at: Date = Date()
    ): Totals {
        val rows = items.map { stats(it, quotes[it.code], dividends, divHist[it.code] ?: emptyList(), at) }
        val mv = rows.sumOf { it.marketValue }
        val cb = rows.sumOf { it.costValue }
        val year = Calendar.getInstance().apply { time = at }.get(Calendar.YEAR).toString()
        val from = at.time - 365L * 86_400_000L
        val last365 = dividends.filter {
            val t = runCatching { YMD.parse(it.payDate) }.getOrNull()
            t != null && t.time >= from
        }.sumOf { it.net }
        return Totals(
            marketValue = mv,
            costValue = cb,
            pnl = mv - cb,
            pnlPct = if (cb > 0) (mv - cb) / cb else null,
            dayPnl = rows.any { it.dayPnl != null }.let { has -> if (has) rows.sumOf { it.dayPnl ?: 0.0 } else null },
            dayQuoteDate = quotes.values.mapNotNull { it.date }.maxOrNull(),
            annualIncome = rows.sumOf { it.annualIncome },
            annualIncomeNet = rows.sumOf { it.annualIncomeNet },
            paidThisYear = dividends.filter { it.payDate.startsWith(year) }.sumOf { it.net },
            paidLast365 = last365,
            paidAll = dividends.sumOf { it.net }
        )
    }

    /** 近 N 个月的收息序列（用于柱状图），返回 月份标签 与 金额 */
    /**
     * 买入后的加权成本：手续费计入成本（买入总投入 = 成交额 + 费）。
     * 抽成纯函数便于单测，VM 不再自己算。
     */
    fun costAfterBuy(oldShares: Double, oldCost: Double, price: Double, qty: Double, fee: Double): Double {
        val newShares = oldShares + qty
        if (newShares <= 0) return oldCost
        val total = price * qty + fee.coerceAtLeast(0.0)
        return (oldCost * oldShares + total) / newShares
    }

    /** 卖出已实现盈亏 =（成交额 - 手续费）- 卖出股数 × 成本价 */
    fun realizedPnl(price: Double, qty: Double, fee: Double, costPrice: Double): Double =
        (price * qty - fee.coerceAtLeast(0.0)) - costPrice * qty

    fun monthlySeries(dividends: List<Dividend>, n: Int = 12, at: Date = Date()): List<Pair<String, Double>> {
        val cal = Calendar.getInstance().apply { time = at }
        val out = ArrayList<Pair<String, Double>>(n)
        for (i in n - 1 downTo 0) {
            val c = Calendar.getInstance().apply { time = at }
            c.add(Calendar.MONTH, -i)
            val y = c.get(Calendar.YEAR); val m = c.get(Calendar.MONTH) + 1
            val key = String.format(Locale.US, "%d-%02d", y, m)
            val sum = dividends.filter { it.payDate.startsWith(key) }.sumOf { it.net }
            out.add((m.toString() + "月") to sum)
        }
        cal.clear()
        return out
    }

    /** 月收息目标进度（0..1） */
    fun goalProgress(annualIncomeNet: Double, monthGoal: Double): Double? =
        if (monthGoal > 0) min(1.0, (annualIncomeNet / 12) / monthGoal) else null

    /** 达到加仓条件的标的：持仓 + 观望一起算 */
    fun yieldHits(
        items: List<LedgerItem>,
        watch: List<WatchItem>,
        quotes: Map<String, Quote>,
        dividends: List<Dividend>,
        divHist: Map<String, List<Dividend>>,
        at: Date = Date()
    ): List<YieldHit> {
        val hits = ArrayList<YieldHit>()
        // 注意：不要用 it 当循环变量名，会和 forEach 的隐式参数冲突
        for (item in items) {
            val th = item.addYield
            if (th <= 0 || !item.isHolding) continue
            val s = stats(item, quotes[item.code], dividends, divHist[item.code] ?: emptyList(), at)
            if (s.priceSource == "按成本") continue
            val y = s.yieldOnPrice ?: continue
            if (y * 100 >= th) {
                hits.add(YieldHit(item.code, item.name, s.price, s.dps, y, th, false))
            }
        }
        for (w in watch) {
            val th = w.addYield
            if (th <= 0) continue
            val price = quotes[w.code]?.price ?: (w.manualPrice ?: 0.0)
            if (price <= 0) continue
            val dps = annualDps(w.code, dividends, divHist[w.code] ?: emptyList(), at)
            if (dps <= 0) continue
            val y = dps / price
            if (y * 100 >= th) {
                hits.add(YieldHit(w.code, w.name, price, dps, y, th, true))
            }
        }
        return hits.sortedByDescending { it.currentYield - it.threshold / 100 }
    }

    // ---------- 逐笔派息预估（对齐网页版 forecast / yearLeft / nextYearData） ----------

    private val YMD_STRICT get() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }

    /** 是否是真实存在的 yyyy-MM-dd 日期（表单校验用） */
    fun isValidDate(s: String): Boolean {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s)) return false
        return runCatching { YMD_STRICT.parse(s) }.isSuccess
    }

    /**
     * 单只标的的派息推算：默认推到未来 365 天，可用 [until] 指定截止日。
     *
     * 建模（与网页版一致）：取「近 3 年里记录最全的那一年」作为派息模式 —— 那一年的月份 + 该月每股派息；
     * 同一年内同月只保留一次（取较晚那条）。这样不会按间隔滚动漂到不存在的月份。
     * 日期落在今天之前或截止日之后的不要；最多返回 12 笔。
     *
     * @param hist 派息史（数据源拉的）；为空时退回用用户自己入账的分红
     */
    fun forecast(
        item: LedgerItem,
        dividends: List<Dividend>,
        hist: List<Dividend> = emptyList(),
        at: Date = Date(),
        until: Date? = null
    ): List<ForecastEvent> {
        if (item.shares <= 0) return emptyList()
        val recs = if (hist.isNotEmpty()) hist.map { it.exDate to it.perShare }
        else dividends.filter { it.code == item.code && it.exDate.isNotBlank() }.map { it.exDate to it.perShare }
        if (recs.isEmpty()) return emptyList()

        val today = startOfDay(at)
        val end = until ?: Date(today.time + 365L * 86_400_000L)
        val curYear = yearOf(today)

        val byYear = HashMap<Int, MutableList<Pair<Date, Double>>>()
        recs.forEach { (ex, per) ->
            if (per <= 0) return@forEach
            val d = runCatching { YMD.parse(ex) }.getOrNull() ?: return@forEach
            val y = yearOf(d)
            if (y < curYear - 3) return@forEach
            byYear.getOrPut(y) { mutableListOf() }.add(d to per)
        }
        var pattern: List<Pair<Date, Double>>? = null
        var patternYear = 0
        byYear.keys.sorted().forEach { y ->
            val list = byYear[y]!!.sortedBy { it.first }
            val p = pattern
            if (p == null || list.size > p.size || (list.size == p.size && y > patternYear)) {
                pattern = list; patternYear = y
            }
        }
        val pat = pattern ?: return emptyList()

        val byMonth = HashMap<Int, Pair<Date, Double>>()
        pat.forEach { p ->
            val m = monthOf(p.first)
            val cur = byMonth[m]
            if (cur == null || p.first.after(cur.first)) byMonth[m] = p
        }

        val out = ArrayList<ForecastEvent>()
        val months = byMonth.keys.sorted()
        for (y in curYear..yearOf(end)) {
            months.forEach { m ->
                val base = byMonth[m]!!
                val c = Calendar.getInstance()
                c.clear()
                c.set(y, m, dayOf(base.first))
                val d = c.time
                if (d.before(today) || d.after(end)) return@forEach
                out.add(
                    ForecastEvent(
                        date = YMD.format(d),
                        perShare = base.second,
                        gross = base.second * item.shares,
                        net = afterTaxDiv(item, d, base.second),
                        buckets = taxBuckets(item, d)
                    )
                )
            }
        }
        return out.sortedBy { it.date }.take(12)
    }

    /** 每只持仓最近的一笔预估派息（按历史节奏推算，不是公告） */
    fun upcomingDividends(
        items: List<LedgerItem>,
        dividends: List<Dividend>,
        divHist: Map<String, List<Dividend>>,
        at: Date = Date(),
        withinDays: Int = 365
    ): List<UpcomingDividend> {
        val end = Date(at.time + withinDays * 86_400_000L)
        return items.mapNotNull { item ->
            forecast(item, dividends, divHist[item.code] ?: emptyList(), at, end)
                .firstOrNull()
                ?.let { UpcomingDividend(item.code, item.name, it) }
        }.sortedBy { it.event.date }
    }

    /** 落在某一年的逐笔预估（明年预估 KPI、今年「剩余预估」都用它） */
    fun forecastInYear(
        item: LedgerItem,
        dividends: List<Dividend>,
        hist: List<Dividend> = emptyList(),
        year: Int,
        at: Date = Date()
    ): List<ForecastEvent> {
        val end = Calendar.getInstance().apply { clear(); set(year, 11, 31, 23, 59, 59) }.time
        val prefix = year.toString() + "-"
        return forecast(item, dividends, hist, at, end).filter { it.date.startsWith(prefix) }
    }

    private fun startOfDay(d: Date): Date =
        Calendar.getInstance().apply { clear(); timeInMillis = dayStart(d) }.time

    private fun dayStart(d: Date): Long {
        val c = Calendar.getInstance()
        c.time = d
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun yearOf(d: Date) = Calendar.getInstance().apply { time = d }.get(Calendar.YEAR)
    private fun monthOf(d: Date) = Calendar.getInstance().apply { time = d }.get(Calendar.MONTH)
    private fun dayOf(d: Date) = Calendar.getInstance().apply { time = d }.get(Calendar.DAY_OF_MONTH)
}
