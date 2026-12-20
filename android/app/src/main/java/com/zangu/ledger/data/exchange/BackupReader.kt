package com.zangu.ledger.data.exchange

import com.zangu.ledger.data.local.TradeEntity
import com.zangu.ledger.domain.model.TradeKey
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** 旧版没有成交流水，null 与新版明确的空数组含义不同。 */
data class LedgerBackup(
    val ledger: LegacyImporter.Parsed, val trades: List<TradeEntity>?, val exportedAt: String? = null
)

object BackupReader {
    // v1 允许网页缺省值。v2 由本应用导出，先拒绝会被旧解析器默认为 0 或跳过的关键字段。
    private fun checkRows(rows: JSONArray, label: String, vararg numbers: String, check: (JSONObject) -> Unit = {}) {
        val ids = hashSetOf<String>()
        for (index in 0 until rows.length()) {
            try {
                val row = rows.getJSONObject(index)
                val id = row.opt("id") as? String
                require(!id.isNullOrBlank() && ids.add(id))
                require(!(row.opt("code") as? String).isNullOrBlank())
                require(numbers.all { field -> (row.opt(field) as? Number)?.toDouble()?.isFinite() == true })
                check(row)
            } catch (e: Exception) {
                throw IllegalArgumentException("第 ${index + 1} 条${label}数据缺失或异常，请检查备份", e)
            }
        }
    }

    private fun validateSnapshot(root: JSONObject, items: JSONArray) {
        checkRows(items, "持仓", "shares", "cost") { row ->
            val lots = row.getJSONArray("lots")
            val keys = hashSetOf<Pair<String, Double>>()
            for (j in 0 until lots.length()) {
                val lot = lots.getJSONObject(j)
                val date = lot.getString("d")
                val qty = lot.getDouble("q")
                LocalDate.parse(date)
                require(qty.isFinite() && qty > 0 && keys.add(date to qty))
            }
        }
        checkRows(root.getJSONArray("watch"), "观望", "addYield")
        checkRows(root.getJSONArray("divs"), "分红", "perShare", "shares", "tax", "net") { row ->
            require(!(row.opt("payDate") as? String).isNullOrBlank())
        }
    }

    fun parse(bytes: ByteArray): LedgerBackup {
        val root = JSONObject(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
        val schema = if (root.has("schemaVersion")) root.getInt("schemaVersion") else 1
        require(schema in 1..ExportMeta.CURRENT_SCHEMA) { "备份版本不支持，请先更新应用" }
        val items = requireNotNull(root.optJSONArray("items") ?: root.optJSONArray("item")) {
            "没有持仓列表，请选择攒股收息 JSON 备份"
        }
        require(root.has("cfg") || root.has("v") || root.has("schemaVersion") || root.has("divs")) {
            "文件不符合账本格式"
        }
        val exportedAt = root.optString("exportedAt").takeIf { it.matches(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d""")) }
        if (schema >= 2) validateSnapshot(root, items)
        val ledger = LegacyImporter.parse(root)
        require(items.length() == ledger.items.size && ledger.items.map { it.id }.distinct().size == ledger.items.size) {
            "持仓数据缺失或有重复编号"
        }
        require(ledger.items.all { it.shares.isFinite() && it.shares >= 0 && it.cost.isFinite() }) {
            "持仓股数或成本不正确"
        }
        if (schema == 1) return LedgerBackup(ledger, null, exportedAt)
        require(root.optJSONObject("cfg") != null && root.optJSONArray("watch") != null &&
            root.optJSONArray("divs") != null && ledger.dividends.size == root.getJSONArray("divs").length() &&
            ledger.watch.size == root.getJSONArray("watch").length()) { "备份中有缺失的配置、分红或观望记录" }
        val trades = requireNotNull(root.optJSONArray("trades")) { "新版备份缺少成交流水" }
        val ids = hashSetOf<Long>()
        val rows = List(trades.length()) { index ->
            try {
                val o = trades.getJSONObject(index)
                val time = if (o.isNull("executionTime")) null else o.getString("executionTime")
                val trade = TradeEntity(o.getLong("id"), o.getString("code"), o.getString("name"),
                    o.getString("side"), o.getString("date"), o.getDouble("price"), o.getDouble("qty"),
                    o.getDouble("fee"), o.getDouble("netAmount"), o.getDouble("costPrice"),
                    o.getLong("createdAt"), time,
                    if (schema < 3 || o.isNull("beforeState")) null else o.getString("beforeState"))
                with(trade) {
                    require(id > 0 && ids.add(id) && code.isNotBlank() && name.isNotBlank())
                    require(side == "buy" || side == "sell")
                    LocalDate.parse(date)
                    require(TradeKey.validTime(time))
                    beforeState?.let { com.zangu.ledger.data.repo.TradeBasis.decode(it) }
                    require(price.isFinite() && price > 0 && qty.isFinite() && qty > 0)
                    require(fee.isFinite() && fee >= 0 && costPrice.isFinite() && netAmount.isFinite())
                    val expected = price * qty + if (side == "buy") fee else -fee
                    require(kotlin.math.abs(expected - netAmount) < 0.005001)
                }
                trade
            } catch (e: Exception) {
                throw IllegalArgumentException("第 ${index + 1} 笔流水格式或金额异常，请检查备份", e)
            }
        }
        return LedgerBackup(ledger, rows, exportedAt)
    }
}
