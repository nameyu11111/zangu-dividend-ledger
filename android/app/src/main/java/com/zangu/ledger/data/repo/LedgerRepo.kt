package com.zangu.ledger.data.repo

import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.CfgEntity
import com.zangu.ledger.data.local.DividendEntity
import com.zangu.ledger.data.local.DividendTombstones
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.ItemStats
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.Lot
import com.zangu.ledger.domain.model.Quote
import com.zangu.ledger.domain.model.Totals
import com.zangu.ledger.domain.model.WatchItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 数据仓库：ui 层唯一数据入口（SOP 一·3）。
 *
 * 职责：把 Room 实体 + 行情缓存 组装成领域模型，并调用 Calc 算派生指标。
 * 不允许在这里写任何 UI 逻辑；也不允许 ui 直接碰 Dao / DataSourceRegistry。
 */
class LedgerRepo(
    private val db: AppDatabase,
    private val sources: DataSourceRegistry,
    /** 用户删掉的分红：自动入账时跳过（测试里可不传） */
    private val tombstones: DividendTombstones? = null
) {
    val cfgFlow: Flow<CfgEntity?> = db.cfgDao().observe()

    /**
     * 启动/刷新时的一次性快照。
     *
     * 为什么要这个：之前 load() 里 items 被查 4 次、quotes 被查 4 次（totals/hits 各自又全表捞一遍），
     * 冷启动要跑 18 次查询。改成并发取一次、纯函数算派生值，降到 7 次。
     */
    data class Snapshot(
        val items: List<LedgerItem>,
        val watch: List<WatchItem>,
        val dividends: List<Dividend>,
        val divHist: Map<String, List<Dividend>>,
        val quotes: Map<String, Quote>,
        val cfg: CfgEntity,
        val logs: List<com.zangu.ledger.data.local.OpLogEntity>,
        val trades: List<com.zangu.ledger.data.local.TradeEntity>,
        val totals: Totals,
        val hits: List<com.zangu.ledger.domain.model.YieldHit>
    )

    suspend fun snapshot(): Snapshot = coroutineScope {
        val itemsA = async { loadItems() }
        val watchA = async { loadWatch() }
        val divsA = async { loadDividends() }
        val histA = async { loadDivHist() }
        val quotesA = async { loadQuotes() }
        val cfgA = async { cfg() }
        val logsA = async { db.opLogDao().recent(6) }
        val tradesA = async { db.tradeDao().all() }

        val items = itemsA.await()
        val watch = watchA.await()
        val divs = divsA.await()
        val hist = histA.await()
        val quotes = quotesA.await()
        Snapshot(
            items = items, watch = watch, dividends = divs, divHist = hist, quotes = quotes,
            cfg = cfgA.await(), logs = logsA.await(), trades = tradesA.await(),
            // 派生值用纯函数算，不再二次查库
            totals = Calc.totals(items, quotes, divs, hist),
            hits = Calc.yieldHits(items, watch, quotes, divs, hist)
        )
    }

    /** 持仓 + 批次 → 领域模型 */
    suspend fun loadItems(): List<LedgerItem> {
        val items = db.itemDao().all()
        val lots = db.lotDao().all().groupBy { it.itemId }
        return items.map { it.toDomain(lots[it.id] ?: emptyList()) }
    }

    /**
     * 观望列表：**排除已在持仓里的代码**（对齐网页版 watchList）。
     * 否则同一只会在阈值区出现两次：一次作持仓、一次作观望。
     */
    suspend fun loadWatch(): List<WatchItem> {
        val held = db.itemDao().all().map { it.code }.toSet()
        return db.watchDao().all()
            .filter { it.code !in held }
            .map { WatchItem(it.id, it.code, it.market, it.name, it.addYield, it.note, it.manualPrice) }
    }

    suspend fun loadDividends(): List<Dividend> =
        db.dividendDao().all().map {
            Dividend(it.id, it.code, it.name, it.exDate, it.payDate, it.perShare, it.shares, it.taxRate, it.net, it.source)
        }

    /** 派息史：code -> 列表 */
    suspend fun loadDivHist(): Map<String, List<Dividend>> =
        db.divHistDao().all().groupBy { it.code }.mapValues { (code, rows) ->
            rows.map { Dividend("h_${it.exDate}", code, code, it.exDate, it.exDate, it.perShare, 0.0, 0.0, 0.0, "hist") }
        }

    suspend fun loadQuotes(): Map<String, Quote> =
        // tradeTime 必须一并读回，否则时间戳丢了，日期永远退回字符串判断
        db.quoteDao().all().associate {
            it.code to Quote(it.code, it.price, it.prevClose, it.chgPct, it.name, it.date, it.tradeTime)
        }

    suspend fun cfg(): CfgEntity = db.cfgDao().get() ?: CfgEntity()

    // ---------- 派生（调用纯函数层，保证口径统一） ----------
    /**
     * 按代码算每股年派息（近 12 个月）。
     * **不依赖该标的是否在持仓里** —— 添加观望时标的还没进 item 表，
     * 之前误用 statsOf() 导致观望股股息率永远是空（已修）。
     */
    suspend fun dpsOf(code: String, dividends: List<Dividend>? = null, divHist: Map<String, List<Dividend>>? = null): Double {
        val divs = dividends ?: loadDividends()
        val hist = divHist?.get(code) ?: loadDivHist()[code] ?: emptyList()
        return Calc.annualDps(code, divs, hist)
    }

    suspend fun statsOf(code: String): ItemStats? {
        val items = loadItems()
        val item = items.firstOrNull { it.code == code } ?: return null
        return Calc.stats(item, loadQuotes()[code], loadDividends(), loadDivHist()[code] ?: emptyList())
    }

    suspend fun totals(): Totals =
        Calc.totals(loadItems(), loadQuotes(), loadDividends(), loadDivHist())

    suspend fun hits(): List<com.zangu.ledger.domain.model.YieldHit> =
        Calc.yieldHits(
            loadItems(), loadWatch(), loadQuotes(), loadDividends(), loadDivHist()
        )

    // ---------- 写入 ----------
    suspend fun saveItem(item: ItemEntity, lots: List<LotEntity>) {
        db.itemDao().upsert(item)
        db.lotDao().deleteByItem(item.id)
        if (lots.isNotEmpty()) db.lotDao().upsertAll(lots)
    }

    suspend fun saveWatch(w: WatchEntity) = db.watchDao().upsert(w)
    suspend fun deleteWatch(code: String) = db.watchDao().deleteByCode(code)
    suspend fun saveDividends(list: List<DividendEntity>) = db.dividendDao().upsertAll(list)
    suspend fun saveCfg(c: CfgEntity) = db.cfgDao().put(c)

    /** 阈值区拖动排序：把顺序写成 sortIndex */
    suspend fun reorder(codes: List<String>) {
        codes.forEachIndexed { idx, code ->
            db.itemDao().setSort(code, idx)
            db.watchDao().setSort(code, idx)
        }
        val c = cfg()
        db.cfgDao().put(c.copy(yieldOrder = codes.joinToString(",")))
    }

    /** 刷新行情：写库后返回成功条数 */
    suspend fun refreshQuotes(): Int {
        val targets = loadItems().map { it.code to it.market } + loadWatch().map { it.code to it.market }
        if (targets.isEmpty()) return 0
        val got = sources.quotes(targets)
        if (got.isEmpty()) return 0
        val now = System.currentTimeMillis()
        db.quoteDao().upsertAll(got.map { (code, q) ->
            com.zangu.ledger.data.local.QuoteEntity(
                code = code, price = q.price, prevClose = q.prevClose,
                chgPct = q.chgPct, name = q.name, date = q.date, updatedAt = now,
                tradeTime = q.tradeTime
            )
        })
        val c = cfg()
        db.cfgDao().put(c.copy(quoteTime = now))
        return got.size
    }

    /** 拉某只标的派息史并落库（用于算股息率） */
    suspend fun syncDivHist(code: String): Int {
        val rows = sources.divHistory(code)
        if (rows.isEmpty()) return 0
        db.divHistDao().upsertAll(rows.map { com.zangu.ledger.data.local.DivHistEntity(it.code, it.exDate, it.perShare) })
        return rows.size
    }

    /**
     * 自动记分红：遍历持仓，把「除权日在买入之后、且还没记过」的派息直接写入。
     *
     * 设计（用户 2026-12-10 定）：持仓后派息默认自动入账，不弹窗、不通知。
     * 只记买入日之后的 —— 买入前的派息不属于自己的收入，绝不能自动写入。
     * 金额按当前持股数 × 每股派息 × 税后系数估算。
     */
    suspend fun autoRecordDividends(): Int {
        val items = loadItems()
        if (items.isEmpty()) return 0
        val recorded = loadDividends()
        val existing = recorded.map { it.code + "|" + it.exDate }.toMutableSet()
        // 自动入账的 id 形如 d_<code>_<原除权日>：用户编辑过除权日后，原来那天仍然算「记过」，
        // 否则下次拉取会把原日期那笔再补一遍，变成重复入账
        recorded.forEach { d ->
            val prefix = "d_" + d.code + "_"
            if (d.id.startsWith(prefix)) existing.add(d.code + "|" + d.id.removePrefix(prefix))
        }
        var added = 0
        for (item in items) {
            if (item.startDate.isBlank()) continue
            runCatching { syncDivHist(item.code) }
            val hist = loadDivHist()[item.code] ?: continue
            val factor = Calc.afterTaxFactor(item)
            // 用户删过的不再补回来
            val deleted = tombstones
            val rows = hist
                .filter { it.exDate >= item.startDate }
                .filter { (item.code + "|" + it.exDate) !in existing }
                .filter { deleted?.contains(DividendTombstones.key(item.code, it.exDate)) != true }
                .map { h ->
                    com.zangu.ledger.data.local.DividendEntity(
                        id = "d_" + item.code + "_" + h.exDate,
                        code = item.code, name = item.name, exDate = h.exDate, payDate = h.exDate,
                        perShare = h.perShare, shares = item.shares,
                        taxRate = (1 - factor) * 100,
                        net = h.perShare * item.shares * factor,
                        source = "auto"
                    )
                }
            if (rows.isNotEmpty()) {
                db.dividendDao().upsertAll(rows)
                rows.forEach { existing.add(it.code + "|" + it.exDate) }
                added += rows.size
            }
        }
        return added
    }

    private fun ItemEntity.toDomain(lots: List<LotEntity>) = LedgerItem(
        id = id, code = code, market = market, name = name,
        shares = shares, cost = cost, manualPrice = manualPrice,
        targetShares = targetShares, addShares = addShares,
        note = note, startDate = startDate, planEvery = planEvery,
        addYield = addYield, lots = lots.map { Lot(it.date, it.qty) }
    )
}
