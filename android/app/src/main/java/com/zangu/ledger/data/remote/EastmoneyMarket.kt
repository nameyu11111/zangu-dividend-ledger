package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Quote
import org.json.JSONObject
import java.time.Instant

/** 备用源。单批一次请求，避免四个同源镜像连环超时。 */
class EastmoneyMarket : MarketDataSource {
    override val name = "东方财富"

    override suspend fun fetchQuotes(codes: List<Pair<String, Int>>): Map<String, Quote> {
        if (codes.isEmpty()) return emptyMap()
        val ids = codes.flatMap { (code, market) ->
            when (Exchange.from(code)) {
                Exchange.CN -> listOf("${if (market == 1) 1 else 0}.$code")
                Exchange.HK -> listOf("116.$code")
                Exchange.US -> listOf("105.$code", "106.$code", "107.$code")
            }
        }
        val path = "/api/qt/ulist.np/get?fltt=2&secids=${ids.joinToString(",")}" +
            "&fields=f2,f3,f12,f13,f14,f18,f124&_=${System.currentTimeMillis()}"
        val body = Http.get("https://push2.eastmoney.com$path", referer = "https://quote.eastmoney.com/",
            timeoutMs = 2800)
        val diff = JSONObject(body).optJSONObject("data")?.optJSONArray("diff") ?: return emptyMap()
        val out = linkedMapOf<String, Quote>()
        for (i in 0 until diff.length()) {
            val d = diff.optJSONObject(i) ?: continue
            val code = d.optString("f12")
            if ("${d.optInt("f13")}.$code" !in ids) continue
            val price = d.optDouble("f2", 0.0)
            val seconds = d.optLong("f124", 0)
            if (!price.isFinite() || price <= 0 || seconds !in 1L..4_102_444_800L) continue
            val stamp = Instant.ofEpochSecond(seconds)
            out[code] = Quote(code, price, d.optDouble("f18", 0.0).takeIf { it.isFinite() && it > 0 },
                d.optDouble("f3", Double.NaN).takeIf { it.isFinite() },
                d.optString("f14").ifBlank { null }, stamp.atZone(Exchange.from(code).zone).toLocalDate().toString(),
                stamp.toEpochMilli())
        }
        return out
    }

    override suspend fun fetchOne(code: String, market: Int) = fetchQuotes(listOf(code to market))[code]
}
