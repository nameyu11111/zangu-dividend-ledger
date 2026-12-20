package com.zangu.ledger.domain.calc

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Quote
import java.time.Instant

/** 常规交易窗口按交易所当地时间计算。节假日、停牌与延迟行情由时间戳再次判断。 */
object MarketHours {
    fun isTrading(now: Instant = Instant.now(), exchange: Exchange = Exchange.CN): Boolean {
        val local = now.atZone(exchange.zone)
        if (local.dayOfWeek.value > 5) return false
        val m = local.hour * 60 + local.minute
        return when (exchange) {
            Exchange.CN -> m in 570..690 || m in 780..900
            Exchange.HK -> m in 570..720 || m in 780..970
            Exchange.US -> m in 570..960
        }
    }

    /** 源内可用但可能延迟的行情可展示。交易时段过旧时还要向下一数据源补查。 */
    fun valid(q: Quote, now: Instant): Boolean = q.price.isFinite() && q.price > 0 &&
        q.tradeTime > 0 && q.tradeTime <= now.toEpochMilli() + 60_000L

    fun timely(q: Quote, now: Instant): Boolean {
        if (!valid(q, now)) return false
        val exchange = Exchange.from(q.code)
        val local = now.atZone(exchange.zone)
        val quoteDay = Instant.ofEpochMilli(q.tradeTime).atZone(exchange.zone).toLocalDate()
        if (q.date != null && q.date != quoteDay.toString()) return false
        if (isTrading(now, exchange)) return now.toEpochMilli() - q.tradeTime <= 120_000L &&
            quoteDay == local.toLocalDate()
        val date = local.toLocalDate()
        var business = if (local.hour * 60 + local.minute < 570) date.minusDays(1) else date
        while (business.dayOfWeek.value > 5) business = business.minusDays(1)
        return quoteDay >= business
    }

    fun status(exchange: Exchange, now: Instant = Instant.now()): String {
        if (isTrading(now, exchange)) return "常规交易时段"
        val t = now.atZone(exchange.zone)
        return if (t.dayOfWeek.value < 6 && exchange != Exchange.US &&
            t.hour * 60 + t.minute in 691..779) "午间休市" else "常规时段外"
    }
}

data class RefreshResult(
    val targets: Set<String>, val received: Set<String>, val advanced: Set<String>,
    val delayed: Set<String>, val checkedAt: Long
) {
    val missing get() = targets - received
    fun summary() = when {
        targets.isEmpty() -> "暂无需要刷新的标的"
        received.isEmpty() -> "行情暂不可用，保留上次数据"
        missing.isNotEmpty() -> "已获取 ${received.size}/${targets.size} 只，部分未返回"
        delayed.isNotEmpty() -> "已获取 ${received.size} 只，${delayed.size} 只行情延迟"
        advanced.isEmpty() -> "已检查 ${received.size} 只，暂无新报价"
        else -> "${advanced.size} 只行情已更新"
    }
}
