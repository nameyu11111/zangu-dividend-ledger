package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Exchange
import org.json.JSONObject
import java.time.Instant

/** 只读派息历史用于估算。海外到账币种、税费与时间以券商记录为准。 */
class ForeignDividends : DividendDataSource {
    override val name = "海外派息历史"
    override suspend fun fetchHistory(code: String): List<DivRecord> {
        if (!Exchange.valid(code)) return emptyList()
        val board = Exchange.from(code)
        if (board == Exchange.CN) return emptyList()
        val rows = runCatching { eastmoney(board, code) }.getOrDefault(emptyList())
        if (rows.isNotEmpty()) return rows
        return chart(board, code)
    }

    private fun eastmoney(board: Exchange, code: String): List<DivRecord> {
        val report = if (board == Exchange.HK) "RPT_HKF10_MAIN_DIVBASIC" else "RPT_USF10_INFO_DIVIDEND"
        val paid = if (board == Exchange.HK) "(IS_BFP=\"0\")" else ""
        val filter = java.net.URLEncoder.encode("(SECURITY_CODE=\"$code\")$paid", "UTF-8")
        val url = "https://datacenter.eastmoney.com/securities/api/data/v1/get?" +
            "reportName=$report&columns=ALL&pageSize=60&filter=$filter&source=SECURITIES&client=PC" +
            "&sortColumns=NOTICE_DATE&sortTypes=-1"
        val data = JSONObject(Http.get(url, timeoutMs = 3500)).optJSONObject("result")
            ?.optJSONArray("data") ?: return emptyList()
        val today = java.time.LocalDate.now(board.zone)
        return (0 until data.length()).mapNotNull { i ->
            val row = data.optJSONObject(i) ?: return@mapNotNull null
            if (row.optString("SECURITY_CODE") != code) return@mapNotNull null
            val rawDate = row.optString("EX_DIVIDEND_DATE").take(10).replace('/', '-')
            val date = runCatching { java.time.LocalDate.parse(rawDate) }.getOrNull() ?: return@mapNotNull null
            if (date > today) return@mapNotNull null
            val amount = perShare(board, row.optString("PLAN_EXPLAIN")) ?: return@mapNotNull null
            DivRecord(code, date.toString(), amount)
        }.distinct().groupBy { it.exDate }.map { (date, list) -> DivRecord(code, date, list.sumOf { it.perShare }) }
    }

    // 只采纳方案里明确以报价币种列出的每股现金。无港币折算金额的人民币分红不能直接用。
    internal fun perShare(board: Exchange, plan: String): Double? {
        val s = plan.replace(" ", "")
        if (!s.startsWith("每股") && !s.startsWith("每1股")) return null
        val amounts = when (board) {
            Exchange.US -> Regex("派([0-9]+(?:[.][0-9]+)?)美元").findAll(s)
            Exchange.HK -> Regex("(?:港币|港元)([0-9]+(?:[.][0-9]+)?)元").findAll(s)
            else -> return null
        }.map { it.groupValues[1].toDouble() }.toList()
        return amounts.sum().takeIf { it > 0 && it.isFinite() }
    }

    private fun chart(board: Exchange, code: String): List<DivRecord> {
        val symbol = when (board) {
            Exchange.CN -> return emptyList()
            Exchange.HK -> code.removePrefix("0") + ".HK"
            Exchange.US -> code.replace('.', '-')
        }
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$symbol?range=5y&interval=1mo&events=div"
        val result = JSONObject(Http.get(url, timeoutMs = 3800))
            .getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val meta = result.getJSONObject("meta")
        if (meta.optString("currency") != board.currency || meta.optString("symbol") != symbol) return emptyList()
        val events = result.optJSONObject("events")?.optJSONObject("dividends") ?: return emptyList()
        return events.keys().asSequence().mapNotNull { key ->
            val event = events.optJSONObject(key) ?: return@mapNotNull null
            val value = event.optDouble("amount")
            val time = event.optLong("date")
            if (value <= 0 || !value.isFinite() || time <= 0 ||
                event.optString("currency", board.currency) != board.currency) return@mapNotNull null
            DivRecord(code, Instant.ofEpochSecond(time).atZone(board.zone).toLocalDate().toString(), value)
        }.groupBy { it.exDate }.map { (date, rows) -> DivRecord(code, date, rows.sumOf { it.perShare }) }
    }
}
