package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Candidate

/**
 * 标的搜索：腾讯 smartbox。
 * 返回 JS 赋值文本 v_hint="sh~600900~长江电力~cjdl~GP-A^sz~000858~..."，
 * 用 ^ 分条、~ 分字段。原生 HTTP 无跨域限制，直接取即可（网页版靠脚本注入绕 CORS）。
 */
object StockSearch {

    private val TYPE_LABEL = mapOf(
        "GP-A" to "股票", "ETF" to "ETF", "LOF" to "LOF", "FJ" to "REIT", "GP" to "股票"
    )

    suspend fun search(keyword: String, exchange: Exchange = Exchange.CN): List<Candidate> {
        if (keyword.isBlank()) return emptyList()
        val url = "https://smartbox.gtimg.cn/s3/?v=2&q=${encodeURIComponent(keyword)}&t=all&_=${System.currentTimeMillis()}"
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val body = runCatching { Http.get(url, timeoutMs = 2800) }.getOrDefault("")
            val found = parse(body.substringAfter("v_hint=\"", "").substringBefore('"'), exchange)
            val code = exchange.normalize(keyword)
            if (code == null || found.any { it.code == code }) return@withContext found
            val exact = runCatching {
                com.zangu.ledger.App.instance.sources.quoteOne(code, Exchange.market(code))
            }.getOrNull() ?: return@withContext found
            listOf(Candidate(code, Exchange.market(code), exact.name ?: code, "股票")) + found
        }
    }

    internal fun parse(raw: String, exchange: Exchange): List<Candidate> {
        if (raw.isBlank()) return emptyList()
        val dec = { s: String ->
            s.replace(Regex("\\\\u([0-9a-fA-F]{4})")) { mm ->
                mm.groupValues[1].toInt(16).toChar().toString()
            }
        }
        return raw.split("^")
            .map { it.split("~") }
            .filter { it.size >= 5 }
            .mapNotNull { f ->
                val board = when (f[0].lowercase()) {
                    "sh", "sz", "bj" -> Exchange.CN
                    "hk" -> Exchange.HK
                    "us" -> Exchange.US
                    else -> return@mapNotNull null
                }
                if (board != exchange) return@mapNotNull null
                val rawCode = if (board == Exchange.US)
                    f[1].replace(Regex("[.](oq|n|am|o)$", RegexOption.IGNORE_CASE), "") else f[1]
                val code = board.normalize(rawCode) ?: return@mapNotNull null
                val type = f[4]
                if (type !in TYPE_LABEL.keys) return@mapNotNull null
                Candidate(
                    code = code,
                    market = Exchange.market(code),
                    name = dec(f[2]),
                    typeLabel = TYPE_LABEL[type] ?: "股票"
                )
            }
            .distinctBy { it.code }
            .take(8)
    }

    private fun encodeURIComponent(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8")
}
