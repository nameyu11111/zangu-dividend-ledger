package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Quote

/**
 * 腾讯行情（兜底源）。网页版用它绕过跨域；原生里作为东财限流时的备胎。
 * 返回格式：v_sh601318="1~名称~代码~现价~昨收~今开~..."，用 ~ 分割取下标。
 */
class TencentMarket : MarketDataSource {

    override val name = "腾讯"

    override suspend fun fetchQuotes(codes: List<Pair<String, Int>>): Map<String, Quote> {
        if (codes.isEmpty()) return emptyMap()
        val list = codes.joinToString(",") { (code, market) -> (if (market == 1) "sh" else "sz") + code }
        val body = Http.get("https://qt.gtimg.cn/q=$list&_=${System.currentTimeMillis()}")
        val out = LinkedHashMap<String, Quote>()
        codes.forEach { (code, market) ->
            val key = "v_" + (if (market == 1) "sh" else "sz") + code
            val m = Regex("$key=\"([^\"]*)\"").find(body) ?: return@forEach
            val f = m.groupValues[1].split("~")
            if (f.size < 34) return@forEach
            val price = f.getOrNull(3)?.toDoubleOrNull() ?: return@forEach
            if (price <= 0) return@forEach
            out[code] = Quote(
                code = code, price = price,
                prevClose = f.getOrNull(4)?.toDoubleOrNull()?.takeIf { it > 0 },
                chgPct = f.getOrNull(32)?.toDoubleOrNull(),
                name = f.getOrNull(1)?.ifBlank { null },
                // 腾讯第 30 位是行情时间 yyyyMMddHHmmss
                date = f.getOrNull(30)?.take(8)?.let { d ->
                    d.take(4) + "-" + d.substring(4, 6) + "-" + d.substring(6, 8)
                },
                tradeTime = f.getOrNull(30)?.let { t ->
                    runCatching {
                        java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US).parse(t)?.time
                    }.getOrNull() ?: 0L
                } ?: 0L
            )
        }
        return out
    }

    override suspend fun fetchOne(code: String, market: Int): Quote? =
        fetchQuotes(listOf(code to market))[code]
}
