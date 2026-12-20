package com.zangu.ledger.data.exchange

import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.CfgEntity
import androidx.room.withTransaction
import kotlinx.coroutines.runBlocking
import com.zangu.ledger.data.local.LotEntity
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
        val json = runBlocking { db.withTransaction { snapshot() } }
        return json.toString(2).toByteArray(Charsets.UTF_8)
    }

    private suspend fun snapshot(): JSONObject {
        val root = JSONObject()
        root.put("v", 1)
        root.put("schemaVersion", ExportMeta.CURRENT_SCHEMA)
        root.put("exportedAt", ymd.format(Date()))
        root.put("appVersion", appVersion)

        val cfg = db.cfgDao()
        val items = db.itemDao()
        val lots = db.lotDao()
        val divs = db.dividendDao()

        val cfgRow = cfg.get() ?: CfgEntity()
        val cfgObj = JSONObject().apply {
            put("annualExpense", cfgRow.annualExpense)
            put("monthGoal", cfgRow.monthGoal)
            put("yearGoal", cfgRow.yearGoal)
            put("taxDefault", cfgRow.taxDefault)
            cfgRow.hkGoal?.let { put("hkGoal", it) }
            cfgRow.hkExpense?.let { put("hkExpense", it) }
            cfgRow.hkTax?.let { put("hkTax", it) }
            cfgRow.usGoal?.let { put("usGoal", it) }
            cfgRow.usExpense?.let { put("usExpense", it) }
            cfgRow.usTax?.let { put("usTax", it) }
            put("quoteTime", cfgRow.quoteTime)
            put("yieldOrder", JSONArray(cfgRow.yieldOrder.split(",").filter { it.isNotBlank() }))
        }
        root.put("cfg", cfgObj)

        val itemRows = items.all()
        val lotRows = lots.all().groupBy { it.itemId }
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
        db.watchDao().all().forEach { w ->
            watchArr.put(JSONObject().apply {
                put("id", w.id); put("code", w.code); put("market", w.market); put("name", w.name)
                put("addYield", w.addYield); put("note", w.note)
                if (w.manualPrice != null) put("price", w.manualPrice)
            })
        }
        root.put("watch", watchArr)

        val divArr = JSONArray()
        divs.all().forEach { d ->
            divArr.put(JSONObject().apply {
                put("id", d.id); put("code", d.code); put("name", d.name)
                put("exDate", d.exDate); put("payDate", d.payDate)
                put("perShare", d.perShare); put("shares", d.shares)
                put("tax", d.taxRate); put("net", d.net); put("src", d.source)
            })
        }
        root.put("divs", divArr)

        val histObj = JSONObject()
        db.divHistDao().all().groupBy { it.code }.forEach { (code, rows) ->
            histObj.put(code, JSONArray().apply {
                rows.forEach { r -> put(JSONObject().apply { put("exDate", r.exDate); put("perShare", r.perShare) }) }
            })
        }
        root.put("divHist", histObj)

        // quotes：行情缓存沿用网页版结构，便于双向互通
        val quotesObj = JSONObject()
        db.quoteDao().all().forEach { q ->
            quotesObj.put(q.code, JSONObject().apply {
                put("price", q.price)
                if (q.prevClose != null) put("prevClose", q.prevClose)
                if (q.chgPct != null) put("chgPct", q.chgPct)
                if (q.name != null) put("name", q.name)
                put("ts", q.updatedAt)
                put("tradeTime", q.tradeTime)
                if (q.date != null) put("dt", q.date)
            })
        }
        root.put("quotes", quotesObj)
        root.put("trades", JSONArray().apply {
            // 保留原始 id 顺序，恢复时不重算历史成本或二次加减仓。
            db.tradeDao().all().forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id)
                    put("code", t.code)
                    put("name", t.name)
                    put("side", t.side)
                    put("date", t.date)
                    t.executionTime?.let { put("executionTime", it) }
                    t.beforeState?.let { put("beforeState", it) }
                    put("price", t.price)
                    put("qty", t.qty)
                    put("fee", t.fee)
                    put("netAmount", t.netAmount)
                    put("costPrice", t.costPrice)
                    put("createdAt", t.createdAt)
                })
            }
        })
        return root
    }

    override fun import(bytes: ByteArray, format: ExchangeFormat): ImportResult {
        require(format == ExchangeFormat.JSON_V1) { "JSON 实现只支持 JSON_V1" }
        return runBlocking { restore(BackupReader.parse(bytes)) }
    }

    /** 恢复已预览的快照，不二次打开可能已被替换的文件。 */
    suspend fun restore(backup: LedgerBackup): ImportResult {
        val parsed = backup.ledger
        db.withTransaction {
            db.itemDao().clear(); db.lotDao().clear(); db.watchDao().clear()
            db.dividendDao().clear()
            // 保留本机通知记录。恢复同一份备份不能再次触发已发送的提醒。
            // v1 的缓存可能不完整，按旧版规则合并。操作日志始终属于本机。
            if (backup.trades != null) {
                db.divHistDao().clear()
                db.quoteDao().clear()
            }
            // v1 无 trades 数组。保持旧版导入语义，保留设备已有流水并在预览中说明。
            backup.trades?.let {
                db.tradeDao().clear()
                db.tradeDao().insertAll(it)
            }
            db.itemDao().upsertAll(parsed.items)
            db.lotDao().upsertAll(parsed.lots)
            db.watchDao().upsertAll(parsed.watch)
            db.dividendDao().upsertAll(parsed.dividends)
            db.divHistDao().upsertAll(parsed.divHist)
            if (parsed.quotes.isNotEmpty()) db.quoteDao().upsertAll(parsed.quotes)
            val local = db.cfgDao().get()
            db.cfgDao().put(parsed.cfg.copy(notifyAsked = local?.notifyAsked ?: false))
        }
        return ImportResult(parsed.items.size, parsed.dividends.size, parsed.watch.size, parsed.warnings, backup.trades?.size)
    }
}
