package com.zangu.ledger.data.remote

import org.json.JSONObject

/**
 * 派息史：股票走东财 RPT_SHAREBONUS_DET；ETF/LOF 该报表查不到，
 * 走天天基金 funddataIndex（网页版实测这条可用）。查不到返回空列表，不抛异常。
 */
class EastmoneyDividend : DividendDataSource {

    override val name = "东方财富/天天基金"

    override suspend fun fetchHistory(code: String): List<DivRecord> {
        if (!code.matches(Regex("[0-9]{6}"))) return emptyList()
        // ① 股票：一次请求
        runCatching { fetchStockDivs(code) }.getOrNull()?.let { if (it.isNotEmpty()) return it }
        // ② 基金：二分翻页，只取今年+去年
        return runCatching { fetchFundDivs(code) }.getOrNull() ?: emptyList()
    }

    private fun fetchStockDivs(code: String): List<DivRecord> {
        val filter = java.net.URLEncoder.encode("(SECURITY_CODE=\"$code\")", "UTF-8")
        val url = "https://datacenter-web.eastmoney.com/api/data/v1/get?reportName=RPT_SHAREBONUS_DET" +
                "&columns=ALL&filter=$filter&pageSize=40&sortColumns=EX_DIVIDEND_DATE&sortTypes=-1" +
                "&source=WEB&client=WEB&_=${System.currentTimeMillis()}"
        val body = Http.get(url)
        val arr = JSONObject(body).optJSONObject("result")?.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<DivRecord>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val per10 = d.optDouble("PRETAX_BONUS_RMB", 0.0)   // 每 10 股派息
            if (per10 <= 0) continue
            val ex = d.optString("EX_DIVIDEND_DATE").take(10)
            if (ex.isBlank()) continue
            out.add(DivRecord(code, ex, per10 / 10.0))
        }
        return out
    }

    /**
     * 天天基金分红：返回 JS 赋值（var jjfh_data=[[代码,简称,权益登记日,除息日,每份分红,发放日],...]），
     * 按基金代码排序，用二分翻页定位，只查今年和去年（股息率按近 12 个月算）。
     */
    private fun fetchFundDivs(code: String): List<DivRecord> {
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        val out = ArrayList<DivRecord>()
        for (y in listOf(year.toString(), (year - 1).toString())) {
            var lo = 1
            var hi = runCatching { fundPage(1, y).second }.getOrDefault(0)
            var steps = 0
            while (lo <= hi && steps < 12) {
                steps++
                val mid = (lo + hi) / 2
                // 不用 getOrElse { break }：lambda 里 break 是实验特性，改为取 null 判断
                val page = runCatching { fundPage(mid, y) }.getOrNull() ?: break
                val rows = page.first
                val total = page.second
                if (total > 0) hi = minOf(hi, total)
                if (rows.isEmpty()) { hi = mid - 1; continue }
                val hit = rows.filter { it.getOrNull(0) == code }
                if (hit.isNotEmpty()) {
                    // 用普通 for 而不是 forEach：需要在命中后 break 跳出二分循环
                    for (r in hit) {
                        val ex = r.getOrNull(3)?.take(10) ?: r.getOrNull(2)?.take(10) ?: ""
                        val per = r.getOrNull(4)?.toDoubleOrNull() ?: 0.0
                        if (ex.isNotBlank() && per > 0) out.add(DivRecord(code, ex, per))
                    }
                    break
                }
                if ((rows.firstOrNull()?.getOrNull(0) ?: "") > code) hi = mid - 1 else lo = mid + 1
            }
        }
        return out
    }

    private fun fundPage(page: Int, year: String): Pair<List<List<String>>, Int> {
        val url = "https://fund.eastmoney.com/Data/funddataIndex_Interface.aspx?dt=8&page=$page" +
                "&rank=BZDM&sort=asc&gs=&ftype=&year=$year&_=${System.currentTimeMillis()}"
        val body = Http.get(url, referer = "https://fund.eastmoney.com/data/fundfenhong.html")
        val pageTotal = Regex("pageinfo\\s*=\\s*\\[(\\d+),").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val arrText = Regex("var jjfh_data=(\\[.*?\\]);", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)
        if (arrText == null) return emptyList<List<String>>() to pageTotal
        val arr = org.json.JSONArray(arrText)
        val rows = ArrayList<List<String>>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.optJSONArray(i) ?: continue
            rows.add((0 until r.length()).map { r.optString(it) })
        }
        return rows to pageTotal
    }
}
