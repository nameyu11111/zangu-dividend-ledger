package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Quote
import org.json.JSONObject

/**
 * 东财行情（主源）。网页版实测有多个镜像域，单域被限流时逐个试。
 * 注意：东财在浏览器里对跨域有限制，但 App 是原生 HTTP，无 CORS 问题；
 * 仍保留多域兜底，因为偶发限流是真实存在的。
 */
class EastmoneyMarket(
    private val hosts: List<String> = listOf(
        "https://push2.eastmoney.com",
        "https://82.push2.eastmoney.com",
        "https://1.push2.eastmoney.com",
        "https://23.push2.eastmoney.com"
    )
) : MarketDataSource {

    override val name = "东方财富"

    override suspend fun fetchQuotes(codes: List<Pair<String, Int>>): Map<String, Quote> {
        if (codes.isEmpty()) return emptyMap()
        val secids = codes.joinToString(",") { (code, market) -> "${if (market == 1) 1 else 0}.$code" }
        val path = "/api/qt/ulist.np/get?fltt=2&secids=$secids" +
                "&fields=f2,f3,f4,f12,f13,f14,f18,f124&_=${System.currentTimeMillis()}"
        for (h in hosts) {
            val body = runCatching { Http.get(h + path, referer = "https://quote.eastmoney.com/") }
                .onFailure { android.util.Log.w("Zangu", "  东财 $h 请求失败: ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: continue
            android.util.Log.d("Zangu", "  东财 $h 响应长度=${body.length}")
            val map = runCatching { parseUlist(body) }
                .onFailure { android.util.Log.w("Zangu", "  东财 $h 解析失败: ${it.message}") }
                .getOrNull() ?: continue
            if (map.isNotEmpty()) return map
        }
        return emptyMap()
    }

    override suspend fun fetchOne(code: String, market: Int): Quote? {
        val secid = "${if (market == 1) 1 else 0}.$code"
        val path = "/api/qt/stock/get?fltt=2&secid=$secid&fields=f43,f57,f58,f60,f170,f124&_=${System.currentTimeMillis()}"
        for (h in hosts) {
            val body = runCatching { Http.get(h + path) }.getOrNull() ?: continue
            val q = runCatching {
                val d = JSONObject(body).optJSONObject("data") ?: return@runCatching null
                val price = d.optDouble("f43", 0.0)
                if (price <= 0) return@runCatching null
                Quote(
                    code = code, price = price,
                    prevClose = d.optDouble("f60", 0.0).takeIf { it > 0 },
                    chgPct = d.optDouble("f170", Double.NaN).takeIf { !it.isNaN() },
                    name = d.optString("f58").ifBlank { null },
                    date = epochToDate(d.optLong("f124", 0)),
                    tradeTime = d.optLong("f124", 0) * 1000
                )
            }.getOrNull()
            if (q != null) return q
        }
        return null
    }

    private fun parseUlist(body: String): Map<String, Quote> {
        val diff = JSONObject(body).optJSONObject("data")?.optJSONArray("diff") ?: return emptyMap()
        val out = LinkedHashMap<String, Quote>()
        for (i in 0 until diff.length()) {
            val d = diff.optJSONObject(i) ?: continue
            val code = d.optString("f12")
            val price = d.optDouble("f2", 0.0)
            if (code.isBlank() || price <= 0) continue
            out[code] = Quote(
                code = code, price = price,
                prevClose = d.optDouble("f18", 0.0).takeIf { it > 0 },
                chgPct = d.optDouble("f3", Double.NaN).takeIf { !it.isNaN() },
                name = d.optString("f14").ifBlank { null },
                date = epochToDate(d.optLong("f124", 0)),
                tradeTime = d.optLong("f124", 0) * 1000
            )
        }
        return out
    }

    private fun epochToDate(sec: Long): String? {
        if (sec <= 0) return null
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date(sec * 1000))
    }
}
