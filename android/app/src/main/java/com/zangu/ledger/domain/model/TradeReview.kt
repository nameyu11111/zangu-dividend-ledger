package com.zangu.ledger.domain.model

import java.time.LocalDate

/** 价格、数量、日期相同且时刻无法区分时才提示重复。旧流水无时刻，仍保守提示。 */
data class TradeKey(
    val code: String, val date: String, val side: String, val price: Double, val qty: Double,
    val time: String? = null
) {
    fun untimed() = if (time == null) this else copy(time = null)

    companion object {
        private val clock = Regex("""(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?""")
        fun validTime(value: String?) = value == null || clock.matches(value)

        // 一方只有时分，另一方有秒时，只比较双方都提供的部分。
        fun timesOverlap(a: String?, b: String?): Boolean =
            a == null || b == null || a.startsWith(b) || b.startsWith(a)
    }
}

data class ReviewedTrade(
    val index: Int, val trade: TradeInput, val before: Double, val selected: Boolean,
    val duplicate: Boolean, val problem: String?, val reconciled: Boolean
)

class TradeReview(
    holdings: List<LedgerItem>, watch: List<WatchItem>, recorded: Set<TradeKey>,
    private val exchange: Exchange = Exchange.CN
) {
    private val recordedByTrade = recorded.groupBy { it.untimed() }
    private val known = holdings.map { it.name to it.code } + watch.map { it.name to it.code }
    private val markets = watch.associate { it.code to it.market } + holdings.associate { it.code to it.market }
    private val initial = holdings.associate { it.code to Position(it.name, it.shares, it.startDate) }
    private data class Position(val name: String, val shares: Double, val start: String)
    private fun normalizedTime(time: String): String = when {
        time.indexOf(':') == 1 -> "0$time"
        (time.length == 4 || time.length == 6) && time.all { it in '0'..'9' } -> time.chunked(2).joinToString(":")
        else -> time
    }

    fun localCode(name: String) = known.filter { it.first == name }.map { it.second }.distinct().singleOrNull()

    /** 返回成交顺序；index 始终为原图中的序号。每次勾选或修订后重新推演持仓。 */
    fun check(
        slips: List<TradeSlip>, choices: Map<Int, Boolean>, today: LocalDate = LocalDate.now()
    ): List<ReviewedTrade> {
        val positions = initial.toMutableMap()
        val seen = mutableMapOf<TradeKey, MutableSet<String>>()
        val names = mutableMapOf<String, String>()
        val order = slips.indices.sortedWith(compareBy({ slips[it].date }, { normalizedTime(slips[it].time) }))
        return order.map { index ->
            val s = slips[index]
            val code = exchange.normalize(s.code.orEmpty()).orEmpty()
            val mapped = localCode(s.name) ?: names[s.name]
            val pos = positions[code]
            val held = pos?.shares ?: 0.0
            val market = markets[code] ?: Exchange.market(code)
            val time = normalizedTime(s.time)
            val t = TradeInput(code, s.name, market, s.sell, s.price.toDoubleOrNull() ?: 0.0,
                s.quantity.toDoubleOrNull() ?: 0.0, s.date.toString(), s.fee.toDoubleOrNull() ?: -1.0, time)
            val valid = s.price.matches(Regex("""\d{1,8}(\.\d{1,4})?""")) &&
                s.quantity.matches(if (exchange == Exchange.US) Regex("""\d{1,10}(\.\d{1,8})?""") else Regex("""\d{1,10}""")) && s.fee.matches(Regex("""\d{1,10}(\.\d{1,2})?""")) &&
                t.price > 0 && t.qty > 0 && t.net > 0
            val reconciled = valid && s.matchesAmount(t.net)
            val problem = when {
                code.isEmpty() -> if (exchange == Exchange.CN) "请填写 6 位证券代码" else "请核对${exchange.title}代码，例如 ${exchange.example}"
                s.name.isBlank() -> "请填写证券名称"
                mapped != null && mapped != code -> "${s.name} 对应 $mapped，请核对代码"
                pos != null && pos.name != s.name -> "$code 对应 ${pos.name}，请核对名称"
                !TradeKey.validTime(time) -> "成交时间无效，请核对"
                !valid -> "请核对价格、股数和手续费"
                !reconciled -> "金额与截图不符，请核对价格、股数和手续费"
                s.date > today -> "成交日期不能晚于今天"
                s.sell && pos == null -> "未匹配到持仓，请核对代码或先补录买入"
                s.sell && pos != null && t.date < pos.start -> "卖出日期早于首次买入"
                s.sell && t.qty > held + 1e-9 -> "卖出超过当时持仓（${java.math.BigDecimal.valueOf(held).stripTrailingZeros().toPlainString()} 股）"
                else -> null
            }
            val key = TradeKey(code, t.date, t.side, t.price, t.qty)
            val duplicate = recordedByTrade[key].orEmpty().any { TradeKey.timesOverlap(time, it.time) } ||
                seen[key].orEmpty().any { TradeKey.timesOverlap(time, it) }
            val selected = choices[index] ?: (problem == null && !duplicate)
            if (selected && problem == null) {
                seen.getOrPut(key) { mutableSetOf() }.add(time)
                names[s.name] = code
                positions[code] = Position(s.name, held + if (s.sell) -t.qty else t.qty,
                    if (held == 0.0 || pos == null) t.date else minOf(pos.start, t.date))
            }
            ReviewedTrade(index, t, held, selected, duplicate, problem, reconciled)
        }
    }
}
