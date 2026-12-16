package com.zangu.ledger.data.repo

import androidx.room.withTransaction
import com.zangu.ledger.data.local.TradeEntity
import com.zangu.ledger.domain.model.TradeInput
import com.zangu.ledger.domain.model.TradeKey
import com.zangu.ledger.domain.model.ReviewedTrade
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.CfgEntity
import com.zangu.ledger.data.local.DividendEntity
import com.zangu.ledger.data.local.DividendTombstones
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.domain.calc.RefreshResult
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.data.local.forMarket
import java.time.Instant
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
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
        val globalCounts: List<Int>,
        val logs: List<com.zangu.ledger.data.local.OpLogEntity>,
        val trades: List<com.zangu.ledger.data.local.TradeEntity>,
        val totals: Totals,
        val hits: List<com.zangu.ledger.domain.model.YieldHit>
    )

    suspend fun snapshot(exchange: Exchange = Exchange.CN): Snapshot = coroutineScope {
        val itemsA = async { loadItems() }
        val watchA = async { loadWatch() }
        val divsA = async { loadDividends() }
        val histA = async { loadDivHist() }
        val quotesA = async { loadQuotes() }
        val cfgA = async { cfg() }
        val logsA = async { db.opLogDao().recent(6) }
        val tradesA = async { db.tradeDao().all() }

        val cfg = cfgA.await()
        fun here(code: String) = Exchange.from(code) == exchange
        val items = itemsA.await().filter { here(it.code) }
        val watch = watchA.await().filter { here(it.code) }
        val divs = divsA.await().filter { here(it.code) }
        val hist = histA.await().filterKeys(::here)
        val quotes = quotesA.await().filterKeys(::here)
        Snapshot(
            items = items, watch = watch, dividends = divs, divHist = hist, quotes = quotes,
            cfg = cfg, logs = logsA.await(), trades = tradesA.await().filter { here(it.code) },
            globalCounts = listOf(itemsA.await().size, watchA.await().size, divsA.await().size, tradesA.await().size),
            // 派生值用纯函数算，不再二次查库
            totals = Calc.totals(items, quotes, divs, hist),
            hits = Calc.yieldHits(items, watch, quotes, divs, hist)
        )
    }

    /** 持仓 + 批次 → 领域模型 */
    suspend fun loadItems(): List<LedgerItem> {
        val items = db.itemDao().all()
        val lots = db.lotDao().all().groupBy { it.itemId }
        val config = cfg()
        return items.map {
            val exchange = Exchange.from(it.code)
            it.toDomain(lots[it.id].orEmpty()).copy(
                estimatedTax = if (exchange == Exchange.CN) 0.0 else config.forMarket(exchange).taxDefault
            )
        }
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

    suspend fun totals(exchange: Exchange = Exchange.CN): Totals = snapshot(exchange).totals

    suspend fun hits(): List<com.zangu.ledger.domain.model.YieldHit> =
        Calc.yieldHits(
            loadItems(), loadWatch(), loadQuotes(), loadDividends(), loadDivHist()
        )

    // ---------- 写入 ----------
    suspend fun saveItem(item: ItemEntity, lots: List<LotEntity>) = db.withTransaction {
        db.itemDao().upsert(item)
        db.lotDao().deleteByItem(item.id)
        if (lots.isNotEmpty()) db.lotDao().upsertAll(lots)
    }

    /** 只允许单批次、无成交流水的期初持仓直接校正股数，其余通过加减仓变动。 */
    suspend fun editHolding(original: LedgerItem, edited: LedgerItem): Boolean = db.withTransaction {
        val current = db.itemDao().byCode(original.code).firstOrNull { it.id == original.id }
            ?: return@withTransaction false
        val lots = db.lotDao().forItem(current.id)
        if (current.toDomain(lots).copy(estimatedTax = original.estimatedTax) != original || original.code != edited.code || original.id != edited.id)
            return@withTransaction false
        val changeQty = edited.shares != original.shares
        if (changeQty && (lots.size > 1 || db.tradeDao().byCode(current.code).isNotEmpty()))
            return@withTransaction false
        val next = current.copy(
            name = edited.name, shares = edited.shares, cost = edited.cost, manualPrice = edited.manualPrice,
            targetShares = edited.targetShares, addShares = edited.addShares, planEvery = edited.planEvery,
            addYield = edited.addYield, note = edited.note, startDate = edited.startDate
        )
        db.itemDao().upsert(next)
        if (lots.size <= 1 && (changeQty || original.startDate != edited.startDate)) {
            db.lotDao().deleteByItem(current.id)
            if (next.shares > 0) db.lotDao().upsertAll(listOf(LotEntity(next.id, next.startDate, next.shares)))
        }
        true
    }

    /** 在同一事务中按核对时的成交顺序入账。任一笔校验失败，整批回滚。 */
    suspend fun recordBatch(rows: List<ReviewedTrade>, confirmedDuplicates: Boolean) {
        require(rows.isNotEmpty()) { "请至少选择一笔交易" }
        db.withTransaction {
            for (row in rows) {
                require(row.selected && row.problem == null && row.reconciled) { "请核对选中记录" }
                try {
                    recordTrade(row.trade, allowNew = !row.trade.sell,
                        allowDuplicate = row.duplicate && confirmedDuplicates)
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("第 ${row.index + 1} 笔 · ${e.message}", e)
                }
            }
        }
    }

    /** 持仓、批次、流水原子写入。按数据库现值计算，避免选图期间的旧快照覆盖新数据。 */
    suspend fun recordTrade(t: TradeInput, allowNew: Boolean, allowDuplicate: Boolean): Double =
        db.withTransaction {
            require(t.price > 0 && t.qty > 0 && t.fee >= 0 && t.net.isFinite()) { "请核对成交数字" }
            require(TradeKey.validTime(t.executionTime)) { "请核对成交时间" }
            val matches = db.itemDao().byCode(t.code)
            require(matches.size <= 1) { "同一代码有多个持仓，请先核对" }
            val old = matches.singleOrNull()
            require(old == null || old.name == t.name) { "名称与持仓不一致，请核对代码" }
            require(old != null || (allowNew && !t.sell)) { "未找到对应持仓" }
            require(!t.sell || t.qty <= (old?.shares ?: 0.0) + 1e-9) { "卖出股数超过持仓" }
            if (!allowDuplicate) {
                require(db.tradeDao().candidates(t.code, t.date, t.side, t.price, t.qty).none {
                    TradeKey.timesOverlap(it.executionTime, t.executionTime)
                }) { "已有相同流水，请重新核对" }
            }
            val now = System.currentTimeMillis()
            val watched = if (old == null) db.watchDao().byCode(t.code) else null
            val base = old ?: ItemEntity("it_${t.code}_$now", t.code, t.market, t.name,
                0.0, 0.0, watched?.manualPrice, 0.0, 0.0, watched?.note.orEmpty(),
                t.date, 1, watched?.addYield ?: 0.0, watched?.sortIndex ?: -1)
            val lots = db.lotDao().forItem(base.id)
            val before = TradeBasis.of(base, lots, existed = old != null, watchId = watched?.id)
            val row = TradeEntity(
                code = t.code, name = t.name, side = t.side, date = t.date,
                price = t.price, qty = t.qty, fee = t.fee, netAmount = t.net,
                costPrice = base.cost, createdAt = now, executionTime = t.executionTime,
                beforeState = before.encode()
            )
            val after = before.applyTrade(row)
            if (old == null) deleteWatch(t.code)
            saveItem(after.asItem(base), after.lots)
            db.tradeDao().insert(row.copy(costPrice = after.cost))
            if (t.sell) Calc.realizedPnl(t.price, t.qty, t.fee, base.cost) else 0.0
        }

    private suspend fun removalFor(row: TradeEntity): TradeRemoval {
        val items = db.itemDao().byCode(row.code)
        val lots = items.singleOrNull()?.let { db.lotDao().forItem(it.id) }.orEmpty()
        return TradeRebuilder.preview(row, items, lots, db.tradeDao().byCode(row.code))
    }

    suspend fun previewDeleteTrade(row: TradeEntity): TradeRemoval = db.withTransaction { removalFor(row) }

    /** 确认和删除之间若账本发生变化，整笔回滚。只删除指定成交，保留独立的分红记录。 */
    suspend fun deleteTrade(preview: TradeRemoval, keepHolding: Boolean = false) = db.withTransaction {
        val t = preview.target
        val plan = removalFor(t)
        require(plan == preview) { "账本已变动，请重新查看删除预览" }
        require(keepHolding == plan.historyOnly) { "请先确认仅删除此笔流水" }
        if (!keepHolding) {
            val original = requireNotNull(plan.original)
            val item = plan.finalItem
            if (item == null) {
                db.lotDao().deleteByItem(original.id)
                db.itemDao().delete(original.id)
                plan.watch?.let {
                    require(db.watchDao().byCode(it.code) == null && db.watchDao().all().none { saved -> saved.id == it.id }) {
                        "观望列表已变动，请重新核对"
                    }
                    db.watchDao().upsert(it)
                }
            } else saveItem(item, plan.finalLots)
            if (plan.replacementRows.isNotEmpty()) {
                check(db.tradeDao().updateAll(plan.replacementRows) == plan.replacementRows.size)
            }
        }
        check(db.tradeDao().deleteOne(t.id, t.code) == 1)
        if (t.beforeState == null) db.opLogDao().removeLegacyTradeLog(t.createdAt,
            (if (t.side == "sell") "减仓 " else "买入 ") + t.name + " ")
    }

    suspend fun setThreshold(id: String, code: String, watch: Boolean, threshold: Double): Boolean {
        require(threshold.isFinite() && threshold >= 0.0)
        val updated = if (watch) db.watchDao().setThreshold(id, code, threshold)
            else db.itemDao().setThreshold(id, code, threshold)
        return updated == 1
    }

    suspend fun saveWatch(w: WatchEntity) = db.watchDao().upsert(w)
    suspend fun deleteWatch(code: String) = db.watchDao().deleteByCode(code)
    suspend fun saveDividends(list: List<DividendEntity>) = db.dividendDao().upsertAll(list)
    suspend fun saveCfg(c: CfgEntity) = db.cfgDao().put(c)

    /** 阈值区拖动排序：把顺序写成 sortIndex */
    suspend fun reorder(codes: List<String>) = db.withTransaction {
        codes.forEachIndexed { idx, code ->
            db.itemDao().setSort(code, idx)
            db.watchDao().setSort(code, idx)
        }
        val c = cfg()
        val others = c.yieldOrder.split(",").filter { it.isNotBlank() && it !in codes }
        db.cfgDao().put(c.copy(yieldOrder = (codes + others).joinToString(",")))
    }

    /** 交易时段内对延迟或倒退的行情补查，网络失败时保留最后有效报价和时间。 */
    suspend fun refreshQuotes(exchange: Exchange = Exchange.CN, clock: () -> Instant = Instant::now): RefreshResult {
        val targets = (loadItems().filter { it.isHolding }.map { it.code to it.market } +
            loadWatch().map { it.code to it.market }).distinctBy { it.first }
            .filter { Exchange.valid(it.first) && Exchange.from(it.first) == exchange }
        val codes = targets.mapTo(linkedSetOf()) { it.first }
        if (codes.isEmpty()) return RefreshResult(codes, emptySet(), emptySet(), emptySet(), clock().toEpochMilli())
        val previous = loadQuotes()
        val gate = Semaphore(3)
        val responses = coroutineScope {
            targets.chunked(40).map { chunk ->
                async {
                    gate.withPermit {
                        val best = linkedMapOf<String, Quote>()
                        withTimeoutOrNull(9500L) {
                            sources.quotes(chunk) { q ->
                                val now = clock()
                                if (MarketHours.valid(q, now) &&
                                    q.tradeTime >= (previous[q.code]?.tradeTime ?: 0L) &&
                                    q.tradeTime >= (best[q.code]?.tradeTime ?: 0L)) best[q.code] = q
                                best[q.code] == q && MarketHours.timely(q, now)
                            }
                        }
                        best
                    }
                }
            }.awaitAll().flatMap { it.values }
        }
        return db.withTransaction {
            val valid = (db.itemDao().all().filter { it.shares > 0 }.map { it.code } +
                db.watchDao().all().map { it.code }).toSet()
            val cached = db.quoteDao().all().associateBy { it.code }
            val now = clock()
            val advanced = mutableSetOf<String>()
            val delayed = mutableSetOf<String>()
            val quotes = responses.mapNotNull { q ->
                val old = cached[q.code]
                if (q.code !in valid || q.tradeTime < (old?.tradeTime ?: 0L)) return@mapNotNull null
                if (old == null || q.tradeTime > old.tradeTime || q.price != old.price) advanced += q.code
                if (!MarketHours.timely(q, now)) delayed += q.code
                com.zangu.ledger.data.local.QuoteEntity(
                    code = q.code, price = q.price, prevClose = q.prevClose, chgPct = q.chgPct,
                    name = q.name, date = q.date, updatedAt = now.toEpochMilli(), tradeTime = q.tradeTime
                )
            }
            if (quotes.isNotEmpty()) {
                db.quoteDao().upsertAll(quotes)
                db.cfgDao().put(cfg().copy(quoteTime = now.toEpochMilli()))
            }
            RefreshResult(codes.intersect(valid), quotes.mapTo(linkedSetOf()) { it.code },
                advanced, delayed, now.toEpochMilli())
        }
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
     * 设计（默认规则）：持仓后派息默认自动入账，不弹窗、不通知。
     * 只记买入日之后的 —— 买入前的派息不属于自己的收入，绝不能自动写入。
     * 金额按当前持股数 × 每股派息 × 税后系数估算。
     */
    suspend fun autoRecordDividends(): Int {
        val items = loadItems().filter { Exchange.from(it.code) == Exchange.CN && it.isHolding && it.startDate.isNotBlank() }
        val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString()
        var added = 0
        for (original in items) {
            try {
                syncDivHist(original.code)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // 离线仍可使用本地派息史。
            }
            added += db.withTransaction {
                // 拉取期间可能发生清仓、改日期、删除分红或恢复账本，写入前必须复核。
                val current = db.itemDao().byCode(original.code).firstOrNull {
                    it.id == original.id && it.shares > 0 && it.startDate.isNotBlank()
                } ?: return@withTransaction 0
                val item = current.toDomain(db.lotDao().forItem(current.id))
                val prefix = "d_${item.code}_"
                val booked = hashSetOf<String>()
                db.dividendDao().byCode(item.code).forEach { d ->
                    booked.add(d.exDate)
                    if (d.id.startsWith(prefix)) booked.add(d.id.removePrefix(prefix))
                }
                val factor = Calc.afterTaxFactor(item)
                val rows = db.divHistDao().byCode(item.code)
                    .filter { it.exDate in item.startDate..today && it.perShare > 0 && it.perShare.isFinite() }
                    .filter { it.exDate !in booked }
                    .filter { tombstones?.contains(DividendTombstones.key(item.code, it.exDate)) != true }
                    .map { h ->
                        DividendEntity(
                            id = prefix + h.exDate, code = item.code, name = item.name,
                            exDate = h.exDate, payDate = h.exDate, perShare = h.perShare,
                            shares = item.shares, taxRate = (1 - factor) * 100,
                            net = h.perShare * item.shares * factor, source = "auto"
                        )
                    }
                if (rows.isNotEmpty()) db.dividendDao().upsertAll(rows)
                rows.size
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
