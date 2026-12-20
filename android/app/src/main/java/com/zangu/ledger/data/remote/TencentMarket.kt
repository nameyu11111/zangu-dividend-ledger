package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Quote
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** 腾讯三地报价所用的时区、日期格式和代码后缀不同。 */
class TencentMarket : MarketDataSource {
    override val name = "腾讯"

    private fun symbol(code: String, market: Int) = when (Exchange.from(code)) {
        Exchange.CN -> (if (market == 1) "sh" else "sz") + code
        Exchange.HK -> "hk$code"
        Exchange.US -> "us$code"
    }

    override suspend fun fetchQuotes(codes: List<Pair<String, Int>>): Map<String, Quote> {
        if (codes.isEmpty()) return emptyMap()
        val list = codes.joinToString(",") { symbol(it.first, it.second) }
        val body = Http.get("https://qt.gtimg.cn/q=$list&_=${System.currentTimeMillis()}",
            timeoutMs = 2600, encoding = "GB18030")
        return parse(body, codes)
    }

    internal fun parse(body: String, codes: List<Pair<String, Int>>): Map<String, Quote> {
        val lines = body.split(';').associate { row ->
            row.substringBefore('=').trim().lowercase(Locale.US) to row.substringAfter('"', "").substringBefore('"')
        }
        return buildMap {
            for ((code, market) in codes) {
                val fields = lines["v_" + symbol(code, market).lowercase(Locale.US)]?.split('~') ?: continue
                if (fields.size < 33) continue
                val price = fields[3].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: continue
                val exchange = Exchange.from(code)
                val reported = fields[2].uppercase(Locale.US)
                if (reported != code && !(exchange == Exchange.US &&
                        reported in listOf("$code.OQ", "$code.N", "$code.AM", "$code.O"))) continue
                val stamp = fields[30].filter { it in '0'..'9' }
                val local = runCatching { LocalDateTime.parse(stamp, format) }.getOrNull() ?: continue
                put(code, Quote(code, price, fields[4].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 },
                    fields[32].toDoubleOrNull()?.takeIf { it.isFinite() }, fields[1].ifBlank { null },
                    local.toLocalDate().toString(), local.atZone(exchange.zone).toInstant().toEpochMilli()))
            }
        }
    }

    override suspend fun fetchOne(code: String, market: Int): Quote? =
        fetchQuotes(listOf(code to market))[code]

    private companion object {
        val format: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuuMMddHHmmss", Locale.US)
            .withResolverStyle(ResolverStyle.STRICT)
    }
}
