package com.zangu.ledger.domain.notify

import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.domain.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

data class AlertOptions(
    val enabled: Boolean = true,
    val yields: Boolean = true,
    val dividends: Boolean = true,
    val leadDays: Int = 7,
    val hideDetails: Boolean = true,
    val usSession: Boolean = false
) {
    val active get() = enabled && (yields || dividends)
}

data class AlertKey(val code: String, val date: String)
data class AlertEvent(val key: AlertKey, val name: String, val ratio: Double, val detail: String)
data class AlertGroup(val forecast: Boolean, val events: List<AlertEvent>) {
    val title get() = if (forecast) "${events.size} 只持仓临近预计分红日" else "${events.size} 只证券股息率达标"
    val body get() = events.take(4).joinToString("、") { "${it.name} ${it.detail}" } +
        (if (events.size > 4) " 等" else "") + (if (forecast) "。按历史推算，以公告为准" else "")
}

/** 只处理符合提醒条件的事件。分红按北京时间，行情按交易所本地交易日去重。 */
object ReminderPolicy {
    val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    fun day(now: Instant): LocalDate = now.atZone(zone).toLocalDate()
    fun quiet(now: Instant) = now.atZone(zone).hour !in 9..19

    fun tradingDay(code: String, now: Instant) = now.atZone(Exchange.from(code).zone).toLocalDate().toString()

    fun allowed(options: AlertOptions, now: Instant, exchange: Exchange): Boolean {
        if (!options.active || !options.yields) return false
        if (exchange == Exchange.US) return options.usSession && MarketHours.isTrading(now, exchange)
        return !quiet(now) && marketWindow(now, exchange)
    }

    fun marketWindow(now: Instant, exchange: Exchange = Exchange.CN): Boolean {
        if (exchange != Exchange.CN) return MarketHours.isTrading(now, exchange)
        val t = now.atZone(zone)
        // 午间和收盘后留出一次系统延后执行的机会，仍须通过行情时间检查。
        return MarketHours.isTrading(now) || (t.dayOfWeek.value <= 5 &&
            (t.toLocalTime() in LocalTime.of(11, 31)..LocalTime.NOON || t.hour == 15))
    }

    fun fresh(quote: Quote?, now: Instant): Boolean {
        if (quote == null || !quote.price.isFinite() || quote.price <= 0 || quote.tradeTime <= 0) return false
        val stamp = Instant.ofEpochMilli(quote.tradeTime)
        return tradingDay(quote.code, stamp) == tradingDay(quote.code, now) && now.toEpochMilli() - quote.tradeTime in -60_000L..4_500_000L &&
            (quote.date.isNullOrBlank() || quote.date == tradingDay(quote.code, now))
    }

    fun groups(
        options: AlertOptions, now: Instant, items: List<LedgerItem>, watch: List<WatchItem>,
        quotes: Map<String, Quote>, dividends: List<Dividend>, history: Map<String, List<Dividend>>,
        sent: Set<AlertKey>
    ): List<AlertGroup> {
        if (!options.active || (quiet(now) && !allowed(options, now, Exchange.US))) return emptyList()
        val today = day(now)
        val out = mutableListOf<AlertGroup>()
        val at = Date.from(now)
        val held = items.filter { it.isHolding }
        if (options.yields) {
            val usable = quotes.filterValues { allowed(options, now, Exchange.from(it.code)) && fresh(it, now) }
            // 排除缺行情的标的，不能用成本或手填价格触发系统推送。
            val hits = Calc.yieldHits(held.filter { it.code in usable }, watch.filter { it.code in usable },
                usable, dividends, history, at)
            val events = hits.distinctBy { it.code }.map { hit ->
                AlertEvent(AlertKey(hit.code, tradingDay(hit.code, now)), hit.name, hit.currentYield,
                    String.format(Locale.US, "%.2f%%", hit.currentYield * 100))
            }.filterNot { it.key in sent }
            if (events.isNotEmpty()) out += AlertGroup(false, events)
        }
        if (options.dividends && !quiet(now)) {
            val last = today.plusDays(options.leadDays.coerceIn(1, 7).toLong())
            val booked = dividends.mapTo(hashSetOf()) { it.code to it.exDate }
            val events = held.flatMap { item ->
                Calc.forecast(item, dividends, history[item.code].orEmpty(), at,
                    Date.from(last.plusDays(1).atStartOfDay(zone).toInstant())).mapNotNull { event ->
                    val date = LocalDate.parse(event.date)
                    if (date !in today..last || (item.code to event.date) in booked) return@mapNotNull null
                    val key = AlertKey("div:${item.code}", event.date)
                    AlertEvent(key, item.name, 0.0, event.date.drop(5))
                }
            }.distinctBy { it.key }.filterNot { it.key in sent }.sortedBy { it.key.date }
            if (events.isNotEmpty()) out += AlertGroup(true, events)
        }
        return out
    }
}
