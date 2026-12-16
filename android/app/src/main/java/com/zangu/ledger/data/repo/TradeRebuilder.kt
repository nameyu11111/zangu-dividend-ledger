package com.zangu.ledger.data.repo

import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.TradeEntity
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.domain.calc.Calc
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs

private const val EPS = 1e-9
private fun same(a: Double, b: Double) = abs(a - b) <= maxOf(EPS, Math.ulp(maxOf(abs(a), abs(b))) * 16)

/** 只记录计算所需的交易前状态。名称、备注、目标和阈值始终保留当前设置。 */
internal data class TradeBasis(
    val itemId: String, val shares: Double, val cost: Double, val start: String,
    val lots: List<LotEntity>, val existed: Boolean, val watchId: String? = null
) {
    fun asItem(item: ItemEntity) = item.copy(shares = shares, cost = cost, startDate = start)

    fun restoreWatch(item: ItemEntity) = watchId?.let {
        WatchEntity(it, item.code, item.market, item.name, item.addYield, item.note, item.manualPrice, item.sortIndex)
    }

    fun matches(other: TradeBasis): Boolean = itemId == other.itemId && same(shares, other.shares) &&
        same(cost, other.cost) && start == other.start && lots.size == other.lots.size &&
        lots.zip(other.lots).all { (a, b) -> a.date == b.date && same(a.qty, b.qty) }

    /** 记账和删除后的重放共用加权成本与先进先出算法。按成交日合并同日同量的批次。 */
    fun applyTrade(row: TradeEntity): TradeBasis {
        require(row.qty.isFinite() && row.qty > 0 && row.price > 0 && row.price.isFinite() &&
            row.fee >= 0 && row.fee.isFinite() && row.netAmount.isFinite()) { "成交数字无效" }
        val sell = row.side == "sell"
        require(sell || row.side == "buy")
        require(!sell || row.qty <= shares + EPS) { "删除后 ${row.date} 的卖出会超过当时持仓，请先核对这笔卖出。" }
        val nextQty = if (sell && same(shares, row.qty)) 0.0 else if (sell) shares - row.qty else shares + row.qty
        val nextCost = if (sell) cost else Calc.costAfterBuy(shares, cost, row.price, row.qty, row.fee)
        require(nextQty.isFinite() && nextCost.isFinite()) { "成交金额过大" }
        val nextStart = when {
            sell -> start
            shares <= 0 || start.isBlank() -> row.date
            else -> minOf(start, row.date)
        }
        val changes = if (sell) {
            var left = row.qty
            lots.mapNotNull { batch ->
                val used = minOf(batch.qty, left)
                left -= used
                batch.copy(qty = batch.qty - used).takeIf { it.qty > EPS && nextQty > 0 }
            }
        } else lots + LotEntity(itemId, row.date, row.qty)
        return TradeBasis(itemId, nextQty, nextCost, nextStart, merge(changes), true)
    }

    fun encode(): String = JSONObject().apply {
        put("id", itemId)
        put("q", shares)
        put("c", cost)
        put("d", start)
        put("existing", existed)
        watchId?.let { put("watch", it) }
        put("lots", JSONArray().apply {
            lots.forEach { lot -> put(JSONArray().put(lot.date).put(lot.qty)) }
        })
    }.toString()

    companion object {
        private fun merge(rows: List<LotEntity>) = rows.groupBy { it.date }.toSortedMap().map { (_, list) ->
            list.first().copy(qty = list.sumOf { it.qty })
        }

        fun of(item: ItemEntity, lots: List<LotEntity>, existed: Boolean = true, watchId: String? = null) =
            TradeBasis(item.id, item.shares, item.cost, item.startDate, merge(lots), existed, watchId)

        fun decode(raw: String): TradeBasis {
            val node = JSONObject(raw)
            val id = node.getString("id")
            val q = node.getDouble("q")
            val cost = node.getDouble("c")
            val start = node.getString("d")
            val existing = node.getBoolean("existing")
            require(id.isNotBlank() && q.isFinite() && q >= 0 && cost.isFinite() && (existing || q == 0.0))
            if (start.isNotBlank()) LocalDate.parse(start)
            val rows = node.getJSONArray("lots")
            val lots = List(rows.length()) { i ->
                val a = rows.getJSONArray(i)
                val date = a.getString(0)
                LocalDate.parse(date)
                val qty = a.getDouble(1)
                require(qty.isFinite() && qty > 0)
                LotEntity(id, date, qty)
            }
            require(existing || lots.isEmpty())
            return TradeBasis(id, q, cost, start, merge(lots), existing, node.optString("watch").ifBlank { null })
        }
    }
}

/** 预览的全量输入在确认时重新读取，禁止在持仓变动后沿用旧结论。 */
@ConsistentCopyVisibility
data class TradeRemoval internal constructor(
    val target: TradeEntity,
    internal val original: ItemEntity?,
    internal val originalLots: List<LotEntity>,
    internal val chain: List<TradeEntity>,
    internal val finalItem: ItemEntity?,
    internal val finalLots: List<LotEntity>,
    internal val replacementRows: List<TradeEntity>,
    internal val watch: WatchEntity?,
    val warning: String? = null,
    val legacy: Boolean = false
) {
    val previousShares get() = original?.shares
    val previousCost get() = original?.cost
    val shares get() = finalItem?.shares ?: 0.0
    val cost get() = finalItem?.cost
    val laterCount get() = replacementRows.count { it.id > target.id }
    val removesPosition get() = original != null && finalItem == null
    val restoresWatch get() = watch != null
    val historyOnly get() = warning != null
}

internal object TradeRebuilder {
    private const val CHANGED = "持仓与原流水不一致，可能已手动调整成本或批次。"
    private const val LEGACY = "旧流水缺少可靠的期初持仓或批次。"

    fun preview(target: TradeEntity, matches: List<ItemEntity>, lots: List<LotEntity>,
                rows: List<TradeEntity>): TradeRemoval {
        val ordered = rows.sortedBy { it.id }
        val item = matches.singleOrNull()
        require(ordered.singleOrNull { it.id == target.id } == target) { "流水已变化，请重新打开" }
        fun only(msg: String) = TradeRemoval(target, item, lots, ordered, item, lots, emptyList(), null, msg)
        if (item == null) return only(if (matches.isEmpty()) "原持仓已删除。" else "同一代码有多条持仓。")
        return try {
            // 新流水从目标的准确快照开始。旧流水从期初开始，须先完整复算至当前并核对。
            val legacy = target.beforeState == null
            val suffix = if (legacy) ordered else ordered.dropWhile { it.id != target.id }
            val current = TradeBasis.of(item, lots)
            val opening = if (legacy) inferOpening(current, ordered) else TradeBasis.decode(requireNotNull(target.beforeState))
            require(opening.itemId == item.id) { CHANGED }
            var replay = opening
            for (row in suffix) {
                row.beforeState?.let { require(replay.matches(TradeBasis.decode(it))) { CHANGED } }
                replay = replay.applyTrade(row)
                require(same(row.costPrice, replay.cost)) { CHANGED }
            }
            require(current.matches(replay)) { if (legacy) LEGACY else CHANGED }
            var after = opening
            val patched = suffix.filterNot { it.id == target.id }.map { row ->
                val before = after
                if (row.side == "sell") require(before.start.isBlank() || row.date >= before.start) {
                    "删除后 ${row.date} 的卖出将早于首次买入，请先核对后续交易。"
                }
                after = before.applyTrade(row)
                row.copy(costPrice = after.cost, beforeState = before.encode())
            }
            TradeRemoval(target, item, lots, ordered, after.asItem(item).takeIf { after.existed }, after.lots,
                patched, after.restoreWatch(item), legacy = legacy)
        } catch (e: IllegalArgumentException) {
            only(e.message?.takeIf { it.startsWith("删除后") || it == CHANGED || it == LEGACY } ?: CHANGED)
        } catch (_: org.json.JSONException) {
            only(CHANGED)
        } catch (_: java.time.DateTimeException) {
            only(CHANGED)
        }
    }

    /** 2.9 仅有成交后成本。反推期初数量与加权成本，验算不通过就不改持仓。 */
    private fun inferOpening(now: TradeBasis, rows: List<TradeEntity>): TradeBasis {
        val first = rows.first()
        val baseQty = now.shares - rows.sumOf { if (it.side == "buy") it.qty else -it.qty }
        require(baseQty >= -EPS) { LEGACY }
        if (same(baseQty, 0.0)) {
            require(first.side == "buy") { LEGACY }
            return TradeBasis(now.itemId, 0.0, 0.0, first.date, emptyList(), false)
        }
        val baseCost = if (first.side == "sell") first.costPrice else
            (first.costPrice * (baseQty + first.qty) - first.netAmount) / baseQty
        require(baseCost.isFinite() && baseCost >= -EPS && now.start.isNotBlank()) { LEGACY }
        val lots = if (rows.none { it.side == "sell" }) {
            val initial = now.lots.associate { it.date to it.qty }.toMutableMap()
            for (row in rows) {
                val qty = (initial[row.date] ?: 0.0) - row.qty
                require(qty >= -EPS) { LEGACY }
                if (qty <= EPS) initial.remove(row.date) else initial[row.date] = qty
            }
            initial.map { (date, qty) -> LotEntity(now.itemId, date, qty) }
        } else {
            // 旧版单批期初仓可用首次持有日还原。不能用后续重新开仓日期倒推已售批次。
            require(now.start <= first.date) { LEGACY }
            listOf(LotEntity(now.itemId, now.start, baseQty))
        }
        require(same(lots.sumOf { it.qty }, baseQty)) { LEGACY }
        return TradeBasis(now.itemId, baseQty, maxOf(0.0, baseCost), lots.minOf { it.date }, lots, true)
    }
}
