package com.zangu.ledger.data.exchange

import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.data.local.CfgEntity
import com.zangu.ledger.data.local.DividendEntity
import com.zangu.ledger.data.local.DivHistEntity
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.WatchEntity
import org.json.JSONObject

/**
 * 网页版备份（localStorage 的 zangu_v1）解析器。
 *
 * 设计为**纯函数**：输入 JSON 文本，输出结构化结果，不碰数据库、不碰 Android API，
 * 因此可以 JVM 单测覆盖（S2 验收要求）。
 * 字段名与网页版严格一致，任何一边改结构都要同步这里并升 schemaVersion。
 */
object LegacyImporter {

    data class Parsed(
        val items: List<ItemEntity>,
        val lots: List<LotEntity>,
        val watch: List<WatchEntity>,
        val dividends: List<DividendEntity>,
        val divHist: List<DivHistEntity>,
        val cfg: CfgEntity,
        val quotes: List<com.zangu.ledger.data.local.QuoteEntity>,
        val warnings: List<String>
    )

    fun parse(json: String): Parsed = parse(JSONObject(json))

    internal fun parse(root: JSONObject): Parsed {
        val warnings = ArrayList<String>()

        // ---- cfg ----
        val cfgObj = root.optJSONObject("cfg") ?: JSONObject()
        val orderArr = cfgObj.optJSONArray("yieldOrder")
        val order = if (orderArr != null) {
            (0 until orderArr.length()).mapNotNull { orderArr.optString(it).takeIf { c -> c.isNotBlank() } }
        } else emptyList()
        val cfg = CfgEntity(
            annualExpense = cfgObj.optDouble("annualExpense", 0.0),
            monthGoal = cfgObj.optDouble("monthGoal", 0.0),
            yearGoal = cfgObj.optDouble("yearGoal", 0.0),
            taxDefault = cfgObj.optDouble("taxDefault", 0.0),
            hkGoal = cfgObj.optDoubleOrNull("hkGoal")?.takeIf { it >= 0.0 },
            hkExpense = cfgObj.optDoubleOrNull("hkExpense")?.takeIf { it >= 0.0 },
            hkTax = cfgObj.optDoubleOrNull("hkTax")?.takeIf { it in 0.0..100.0 },
            usGoal = cfgObj.optDoubleOrNull("usGoal")?.takeIf { it >= 0.0 },
            usExpense = cfgObj.optDoubleOrNull("usExpense")?.takeIf { it >= 0.0 },
            usTax = cfgObj.optDoubleOrNull("usTax")?.takeIf { it in 0.0..100.0 },
            yieldOrder = order.joinToString(","),
            quoteTime = cfgObj.optLong("quoteTime", 0L)
        )

        // ---- items + lots ----
        val items = ArrayList<ItemEntity>()
        val lots = ArrayList<LotEntity>()
        val itemsArr = root.optJSONArray("items") ?: root.optJSONArray("item")
        if (itemsArr == null) warnings.add("备份里没有 items 字段")
        else for (i in 0 until itemsArr.length()) {
            val o = itemsArr.optJSONObject(i) ?: continue
            val code = o.optStr("code").trim()
            if (code.isBlank()) { warnings.add("第 ${i + 1} 条持仓缺代码，已跳过"); continue }
            val id = o.optStr("id").ifBlank { "it_" + code }
            val shares = o.optDouble("shares", 0.0)
            val cost = o.optDouble("cost", 0.0)
            items.add(
                ItemEntity(
                    id = id,
                    code = code,
                    market = o.optInt("market", Exchange.market(code)),
                    name = o.optStr("name").ifBlank { code },
                    shares = shares,
                    cost = cost,
                    manualPrice = o.optDoubleOrNull("price"),
                    targetShares = o.optDouble("target", 0.0),
                    addShares = o.optDouble("add", 0.0),
                    note = o.optStr("note"),
                    startDate = com.zangu.ledger.ui.Fmt.date(o.optStr("startDate")),
                    planEvery = o.optInt("planEvery", 1).coerceIn(1, 12),
                    addYield = o.optDouble("addYield", 0.0),
                    sortIndex = order.indexOf(code).takeIf { it >= 0 } ?: -1
                )
            )
            // lots：网页版老数据可能没有 lots，用「整体算一批」兜底（与网页版 normalize 一致）
            val lotArr = o.optJSONArray("lots")
            if (lotArr != null && lotArr.length() > 0) {
                for (j in 0 until lotArr.length()) {
                    val l = lotArr.optJSONObject(j) ?: continue
                    val q = l.optDouble("q", 0.0)
                    val d = l.optString("d").take(10)
                    if (q > 0 && d.isNotBlank()) lots.add(LotEntity(itemId = id, date = d, qty = q))
                }
            } else if (shares > 0) {
                val d = o.optStr("startDate").take(10).ifBlank { "2020-01-01" }
                lots.add(LotEntity(itemId = id, date = d, qty = shares))
            }
        }

        // ---- watch ----
        val watch = ArrayList<WatchEntity>()
        val watchArr = root.optJSONArray("watch")
        if (watchArr != null) for (i in 0 until watchArr.length()) {
            val o = watchArr.optJSONObject(i) ?: continue
            val code = o.optStr("code").trim()
            if (code.isBlank()) { warnings.add("第 ${i + 1} 条观望缺代码，已跳过"); continue }
            if (items.any { it.code == code }) { warnings.add("$code 既在持仓又在观望，已跳过观望"); continue }
            watch.add(
                WatchEntity(
                    id = o.optStr("id").ifBlank { "w_" + code },
                    code = code,
                    market = o.optInt("market", Exchange.market(code)),
                    name = o.optStr("name").ifBlank { code },
                    addYield = o.optDouble("addYield", 0.0),
                    note = o.optStr("note"),
                    manualPrice = o.optDoubleOrNull("price"),
                    sortIndex = order.indexOf(code).takeIf { it >= 0 } ?: -1
                )
            )
        }

        // ---- dividends ----
        val dividends = ArrayList<DividendEntity>()
        val divArr = root.optJSONArray("divs")
        if (divArr != null) for (i in 0 until divArr.length()) {
            val o = divArr.optJSONObject(i) ?: continue
            val code = o.optStr("code").trim()
            val payDate = o.optStr("payDate").ifBlank { o.optStr("exDate") }.take(10)
            if (code.isBlank() || payDate.isBlank()) { warnings.add("第 ${i + 1} 笔分红缺代码或日期，已跳过"); continue }
            val perShare = o.optDouble("perShare", 0.0)
            val shares = o.optDouble("shares", 0.0)
            val taxRate = o.optDouble("tax", 0.0)
            // net 优先用备份里的值；缺失则按 派息×股数×(1-税率) 重算（与网页版一致）
            val net = if (o.has("net")) o.optDouble("net", 0.0)
                      else perShare * shares * (1 - taxRate / 100)
            dividends.add(
                DividendEntity(
                    id = o.optStr("id").ifBlank { "d_" + code + "_" + payDate },
                    code = code,
                    name = o.optStr("name").ifBlank { code },
                    exDate = o.optStr("exDate").ifBlank { payDate }.take(10),
                    payDate = payDate,
                    perShare = perShare,
                    shares = shares,
                    taxRate = taxRate,
                    net = net,
                    source = o.optStr("src").ifBlank { "manual" }
                )
            )
        }

        // ---- divHist（派息史，算股息率用）----
        val divHist = ArrayList<DivHistEntity>()
        val histObj = root.optJSONObject("divHist")
        if (histObj != null) {
            val keys = histObj.keys()
            while (keys.hasNext()) {
                val code = keys.next()
                val arr = histObj.optJSONArray(code) ?: continue
                for (j in 0 until arr.length()) {
                    val o = arr.optJSONObject(j) ?: continue
                    val ex = o.optStr("exDate").take(10)
                    val per = o.optDouble("perShare", 0.0)
                    if (ex.isNotBlank() && per > 0) divHist.add(DivHistEntity(code, ex, per))
                }
            }
        }

        // ---- quotes（行情缓存）：导入后立刻能看到上次的市价，不必等联网 ----
        val quotes = ArrayList<com.zangu.ledger.data.local.QuoteEntity>()
        val quotesObj = root.optJSONObject("quotes")
        if (quotesObj != null) {
            val keys = quotesObj.keys()
            while (keys.hasNext()) {
                val code = keys.next()
                val o = quotesObj.optJSONObject(code) ?: continue
                val price = o.optDouble("price", 0.0)
                if (price <= 0) continue
                quotes.add(
                    com.zangu.ledger.data.local.QuoteEntity(
                        code = code, price = price,
                        prevClose = o.optDoubleOrNull("prevClose"),
                        chgPct = o.optDoubleOrNull("chgPct"),
                        name = o.optStr("name").ifBlank { null },
                        date = o.optStr("dt").take(10).ifBlank { null },
                        updatedAt = o.optLong("ts", 0L),
                        tradeTime = o.optLong("tradeTime", o.optLong("ts", 0L))
                    )
                )
            }
        }

        return Parsed(items, lots, watch, dividends, divHist, cfg, quotes, warnings)
    }

    /**
     * JSONObject.optString 遇到 JSON null 会返回字符串 "null"（真实踩坑：界面显示「行情 null 更新」）。
     * 统一清洗掉，避免脏字符串进数据库。
     */
    private fun JSONObject.optStr(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val v = optString(key)
        return if (v == "null") "" else v
    }

    /** JSONObject.optDouble 对 null 会返回 NaN，这里统一成 null，避免脏数据 */
    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val d = optDouble(key, Double.NaN)
        return if (d.isNaN()) null else d
    }
}
