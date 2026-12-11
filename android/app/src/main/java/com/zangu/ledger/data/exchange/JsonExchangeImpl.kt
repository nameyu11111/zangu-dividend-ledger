package com.zangu.ledger.data.exchange

import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.CfgEntity
import com.zangu.ledger.data.local.DividendEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.WatchEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * JSON 导入导出实现：输出结构与网页版 zangu_v1 **双向兼容**。
 * 也就是说：App 导出的备份能被网页版导入，网页版导出的能被 App 导入。
 */
class JsonExchangeImpl(private val db: AppDatabase, private val appVersion: String) : LedgerExchange {

    private val ymd = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    override fun export(format: ExchangeFormat): ByteArray {
        require(format == ExchangeFormat.JSON_V1) { "JSON 实现只支持 JSON_V1" }
        val root = JSONObject()
        root.put("v", 1)
        root.put("schemaVersion", ExportMeta.CURRENT_SCHEMA)
        root.put("exportedAt", ymd.format(Date()))
        root.put("appVersion", appVersion)

        val cfg = db.cfgDao()
        val items = db.itemDao()
        val lots = db.lotDao()
        val divs = db.dividendDao()

        // 同步读取（导出通常在后台线程，Room 的 suspend 在这里用 runBlocking 拿一次快照）
        val cfgRow = kotlinx.coroutines.runBlocking { cfg.get() } ?: CfgEntity()
        val cfgObj = JSONObject().apply {
            put("annualExpense", cfgRow.annualExpense)
            put("monthGoal", cfgRow.monthGoal)
            put("yearGoal", cfgRow.yearGoal)
            put("taxDefault", cfgRow.taxDefault)
            put("quoteTime", cfgRow.quoteTime)
            put("yieldOrder", JSONArray(cfgRow.yieldOrder.split(",").filter { it.isNotBlank() }))
        }
        root.put("cfg", cfgObj)

        val itemRows = kotlinx.coroutines.runBlocking { items.all() }
        val lotRows = kotlinx.coroutines.runBlocking { lots.all() }.groupBy { it.itemId }
        val itemArr = JSONArray()
        itemRows.forEach { it ->
            itemArr.put(JSONObject().apply {
                put("id", it.id); put("code", it.code); put("market", it.market); put("name", it.name)
                put("shares", it.shares); put("cost", it.cost)
                if (it.manualPrice != null) put("price", it.manualPrice)
                put("target", it.targetShares); put("add", it.addShares)
                put("note", it.note); put("startDate", it.startDate)
                put("planEvery", it.planEvery); put("addYield", it.addYield)
                put("lots", JSONArray().apply {
                    (lotRows[it.id] ?: emptyList<LotEntity>()).forEach { l ->
                        put(JSONObject().apply { put("d", l.date); put("q", l.qty) })
                    }
                })
            })
        }
        root.put("items", itemArr)

        val watchArr = JSONArray()
        kotlinx.coroutines.runBlocking { db.watchDao().all() }.forEach { w ->
            watchArr.put(JSONObject().apply {
                put("id", w.id); put("code", w.code); put("market", w.market); put("name", w.name)
                put("addYield", w.addYield); put("note", w.note)
                if (w.manualPrice != null) put("price", w.manualPrice)
            })
        }
        root.put("watch", watchArr)

        val divArr = JSONArray()
        kotlinx.coroutines.runBlocking { divs.all() }.forEach { d ->
            divArr.put(JSONObject().apply {
                put("id", d.id); put("code", d.code); put("name", d.name)
                put("exDate", d.exDate); put("payDate", d.payDate)
                put("perShare", d.perShare); put("shares", d.shares)
                put("tax", d.taxRate); put("net", d.net); put("src", d.source)
            })
        }
        root.put("divs", divArr)

        val histObj = JSONObject()
        kotlinx.coroutines.runBlocking { db.divHistDao().all() }.groupBy { it.code }.forEach { (code, rows) ->
            histObj.put(code, JSONArray().apply {
                rows.forEach { r -> put(JSONObject().apply { put("exDate", r.exDate); put("perShare", r.perShare) }) }
            })
        }
        root.put("divHist", histObj)

        // quotes：行情缓存沿用网页版结构，便于双向互通
        val quotesObj = JSONObject()
        kotlinx.coroutines.runBlocking { db.quoteDao().all() }.forEach { q ->
            quotesObj.put(q.code, JSONObject().apply {
                put("price", q.price)
                if (q.prevClose != null) put("prevClose", q.prevClose)
                if (q.chgPct != null) put("chgPct", q.chgPct)
                if (q.name != null) put("name", q.name)
                put("ts", q.updatedAt)
                if (q.date != null) put("dt", q.date)
            })
        }
        root.put("quotes", quotesObj)
        return root.toString(2).toByteArray(Charsets.UTF_8)
    }

    override fun import(bytes: ByteArray, format: ExchangeFormat): ImportResult {
        require(format == ExchangeFormat.JSON_V1) { "JSON 实现只支持 JSON_V1" }
        val parsed = LegacyImporter.parse(bytes.toString(Charsets.UTF_8))
        // 覆盖式导入：与网页版「导入备份会覆盖当前全部数据」保持一致
        kotlinx.coroutines.runBlocking {
            db.itemDao().clear(); db.lotDao().clear(); db.watchDao().clear()
            db.dividendDao().clear()
            db.itemDao().upsertAll(parsed.items)
            db.lotDao().upsertAll(parsed.lots)
            db.watchDao().upsertAll(parsed.watch)
            db.dividendDao().upsertAll(parsed.dividends)
            db.divHistDao().upsertAll(parsed.divHist)
            if (parsed.quotes.isNotEmpty()) db.quoteDao().upsertAll(parsed.quotes)
            db.cfgDao().put(parsed.cfg)
        }
        return ImportResult(parsed.items.size, parsed.dividends.size, parsed.watch.size, parsed.warnings)
    }
}
