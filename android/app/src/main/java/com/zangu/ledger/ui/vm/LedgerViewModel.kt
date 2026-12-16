package com.zangu.ledger.ui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zangu.ledger.App
import android.net.Uri
import androidx.room.withTransaction
import com.zangu.ledger.BuildConfig
import com.zangu.ledger.data.exchange.BackupReader
import com.zangu.ledger.data.exchange.ExchangeFormat
import com.zangu.ledger.data.exchange.JsonExchangeImpl
import com.zangu.ledger.data.exchange.LedgerBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.domain.model.TradeInput
import com.zangu.ledger.domain.model.ReviewedTrade
import com.zangu.ledger.data.remote.StockSearch
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.domain.calc.RefreshResult
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.data.local.forMarket
import com.zangu.ledger.data.local.withMarket
import android.os.SystemClock
import java.time.Instant
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.domain.model.Dividend
import kotlinx.coroutines.CancellationException
import com.zangu.ledger.domain.model.LedgerItem
import com.zangu.ledger.domain.model.Quote
import com.zangu.ledger.domain.model.Totals
import com.zangu.ledger.domain.model.WatchItem
import com.zangu.ledger.domain.model.YieldHit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 全应用共享的 ViewModel（SOP 三·4：状态驱动，页面只读 UiState）。
 * 后续加页面不用改这里；加新数据字段时在 UiState 里加并同步 load()。
 */
data class UiState(
    val loading: Boolean = true,
    val globalCounts: List<Int> = listOf(0, 0, 0, 0),
    val exchange: Exchange = Exchange.CN,
    val lastCheck: RefreshResult? = null,
    val checking: Boolean = false,
    val items: List<LedgerItem> = emptyList(),
    val watch: List<WatchItem> = emptyList(),
    val dividends: List<Dividend> = emptyList(),
    /** 标的派息史：算股息率必须用它（用户入账的 dividends 可能为 0 笔） */
    val divHist: Map<String, List<Dividend>> = emptyMap(),
    val quotes: Map<String, Quote> = emptyMap(),
    val totals: Totals = Totals(0.0, 0.0, 0.0, null, null, null, 0.0, 0.0, 0.0, 0.0, 0.0),
    val hits: List<YieldHit> = emptyList(),
    val yieldOrder: List<String> = emptyList(),
    val monthGoal: Double = 0.0,
    val annualExpense: Double = 0.0,
    val taxDefault: Double = 0.0,
    val quoteDate: String? = null,
    /** 行情接口时间戳（毫秒），用于「今日/昨天」 */
    val quoteTime: Long = 0L,
    /** App 最近一次成功拉取行情的本地时间（毫秒），用于顶栏「行情 xx:xx 更新」 */
    val refreshedAt: Long = 0L,
    val refreshing: Boolean = false,
    /** 最近操作日志（持仓页底部显示） */
    val logs: List<com.zangu.ledger.data.local.OpLogEntity> = emptyList(),
    /** 买卖成交记录（含手续费），用于已实现盈亏 */
    val trades: List<com.zangu.ledger.data.local.TradeEntity> = emptyList(),
    val toast: String? = null,
    val backupProgress: String? = null,
    val backupPreview: LedgerBackup? = null,
    // ---- 添加观望（S6）----
    val searchKeyword: String = "",
    val candidates: List<com.zangu.ledger.domain.model.Candidate> = emptyList(),
    val searching: Boolean = false,
    val selectedCodes: Set<String> = emptySet()
) {
    val hasData: Boolean get() = items.isNotEmpty()
}

class LedgerViewModel : ViewModel() {

    private val repo = App.instance.repo
    private val scheduler = App.instance.scheduler
    private var activeRequest: kotlinx.coroutines.Job? = null
    private var manualFeedback: ((String) -> Unit)? = null
    private var startedAt = -60_000L
    private val historyChecks = mutableMapOf<String, Long>()
    private var historyTask: kotlinx.coroutines.Job? = null

    private val prefs = App.instance.getSharedPreferences("display", android.content.Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UiState(exchange = Exchange.entries.firstOrNull {
        it.name == prefs.getString("exchange", "CN")
    } ?: Exchange.CN))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var loadTask: kotlinx.coroutines.Job? = null

    init { load() }

    fun selectExchange(exchange: Exchange) {
        if (state.value.exchange == exchange || state.value.backupProgress != null) return
        activeRequest?.cancel()
        activeRequest = null
        manualFeedback = null
        startedAt = -60_000L
        historyTask?.cancel()
        nameSearchJob?.cancel()
        searchJob?.cancel()
        prefs.edit().putString("exchange", exchange.name).apply()
        _state.value = UiState(exchange = exchange)
        load()
    }

    fun load() {
        loadTask?.cancel()
        loadTask = viewModelScope.launch {
            // 首次加载：先亮出已有数据（不白屏），再拉最新
            val board = state.value.exchange
            val snap = withContext(Dispatchers.Default) { repo.snapshot(board) }
            val settings = snap.cfg.forMarket(board)
            if (state.value.exchange != board) return@launch
            val heldQuotes = snap.items.filter { it.isHolding }.mapNotNull { snap.quotes[it.code] }
            _state.value = _state.value.copy(
                items = snap.items,
                globalCounts = snap.globalCounts,
                watch = snap.watch,
                dividends = snap.dividends,
                divHist = snap.divHist,
                quotes = snap.quotes,
                totals = snap.totals,
                hits = snap.hits,
                yieldOrder = snap.cfg.yieldOrder.split(",").filter { it.isNotBlank() && Exchange.from(it) == board },
                monthGoal = settings.monthGoal,
                annualExpense = settings.annualExpense,
                taxDefault = settings.taxDefault,
                quoteDate = heldQuotes.mapNotNull { it.date }.maxOrNull(),
                quoteTime = heldQuotes.maxOfOrNull { it.tradeTime } ?: 0L,
                refreshedAt = snap.cfg.quoteTime,
                logs = snap.logs,
                trades = snap.trades,
                loading = false
            )
        }
    }

    /** 前台共用一次请求。手动刷新可以接管进行中的自动刷新，派息史永远不阻塞报价显示。 */
    fun refresh(onDone: (String) -> Unit = ::toast) {
        manualFeedback = onDone
        if (activeRequest?.isActive == true) {
            _state.value = _state.value.copy(refreshing = true)
            return
        }
        requestQuotes()
    }

    private fun requestQuotes() {
        if (activeRequest?.isActive == true) return
        val exchange = state.value.exchange
        startedAt = SystemClock.elapsedRealtime()
        activeRequest = viewModelScope.launch {
            _state.value = state.value.copy(checking = true, refreshing = manualFeedback != null)
            try {
                val result = try {
                    repo.refreshQuotes(exchange)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Zangu", "刷新行情失败 ${e.javaClass.simpleName}")
                    RefreshResult((state.value.items.map { it.code } + state.value.watch.map { it.code }).toSet(),
                        emptySet(), emptySet(), emptySet(), System.currentTimeMillis())
                }
                if (exchange != state.value.exchange) return@launch
                _state.value = state.value.copy(lastCheck = result)
                if (result.received.isNotEmpty()) load()
                manualFeedback?.invoke(result.summary())
                val now = SystemClock.elapsedRealtime()
                val pending = result.targets.filter { code ->
                    val interval = if (state.value.divHist[code].isNullOrEmpty()) 600_000L else 21_600_000L
                    (exchange != Exchange.CN || manualFeedback != null) &&
                        (manualFeedback != null || now - (historyChecks[code] ?: -interval) >= interval)
                }
                if (pending.isNotEmpty() && historyTask?.isActive != true) historyTask = viewModelScope.launch {
                    for (code in pending) {
                        if (!isActive) break
                        historyChecks[code] = now
                        if (runCatching { repo.syncDivHist(code) }.getOrDefault(0) > 0) load()
                    }
                }
                if (result.received.isNotEmpty()) viewModelScope.launch { scheduler.runCheckNow() }
            } finally {
                if (exchange == state.value.exchange) {
                    manualFeedback = null
                    _state.value = state.value.copy(checking = false, refreshing = false)
                }
            }
        }
    }

    /** 写一条操作日志，并顺带清理过期日志（90 天前的删掉，避免无限堆积） */
    private fun log(text: String) {
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                App.instance.db.opLogDao().insert(
                    com.zangu.ledger.data.local.OpLogEntity(
                        date = com.zangu.ledger.ui.Fmt.date(
                            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                                .format(java.util.Date(now))
                        ),
                        text = text, createdAt = now
                    )
                )
                // 清理：操作日志 90 天、通知日志 30 天
                val cal = java.util.Calendar.getInstance()
                cal.add(java.util.Calendar.DAY_OF_YEAR, -90)
                val before90 = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
                App.instance.db.opLogDao().purgeBefore(before90)
                cal.time = java.util.Date(now)
                cal.add(java.util.Calendar.DAY_OF_YEAR, -30)
                val before30 = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(cal.time)
                App.instance.db.notifyLogDao().purgeBefore(before30)
            }
        }
    }

    /** 回到前台和标的变化时查一次，盘中每 15 秒，网络失败或缺数据时短间隔再试。 */
    fun refreshQuotesSilently(resumed: Boolean = false) {
        val st = state.value
        if (st.loading || (st.items.none { it.isHolding } && st.watch.isEmpty())) return
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        val failed = st.lastCheck?.missing?.isNotEmpty() == true
        val trading = MarketHours.isTrading(Instant.now(), st.exchange)
        val period = when {
            resumed || st.lastCheck?.targets != (st.items.filter { it.isHolding }.map { it.code } + st.watch.map { it.code }).toSet() -> 1_500L
            trading && failed -> 6_000L
            trading -> 15_000L
            failed -> 120_000L
            else -> 900_000L
        }
        if (elapsed >= period) requestQuotes()
    }

    fun toast(msg: String) { _state.value = _state.value.copy(toast = msg) }
    fun clearToast() { _state.value = _state.value.copy(toast = null) }

    // ---------- 写入：持仓 ----------
    fun saveItem(item: ItemEntity, lots: List<LotEntity>, done: () -> Unit = {}) {
        viewModelScope.launch {
            repo.saveItem(item, lots)
            load(); done()
        }
    }

    fun deleteItem(id: String, done: () -> Unit = {}) {
        viewModelScope.launch {
            val name = repo.loadItems().firstOrNull { it.id == id }?.name ?: ""
            log("删除持仓 $name")
            App.instance.db.withTransaction {
                App.instance.db.itemDao().delete(id)
                App.instance.db.lotDao().deleteByItem(id)
            }
            load(); done()
        }
    }

    fun addPosition(
        item: LedgerItem, price: Double, qty: Double, dateRaw: String, fee: Double = 0.0,
        done: () -> Unit = {}
    ) = saveTrade(TradeInput(item.code, item.name, item.market, false, price, qty,
        Fmt.date(dateRaw), fee.coerceAtLeast(0.0))) { done() }

    fun reducePosition(
        item: LedgerItem, price: Double, qty: Double, dateRaw: String, fee: Double = 0.0,
        done: (Double) -> Unit = {}
    ) = saveTrade(TradeInput(item.code, item.name, item.market, true, price, qty,
        Fmt.date(dateRaw), fee.coerceAtLeast(0.0)), done = done)

    // 批量识别按唯一证券名请求，不能用会取消上一笔的输入框联想任务。
    suspend fun exactStockCode(name: String): String? =
        StockSearch.search(name, state.value.exchange).filter { it.name == name }.map { it.code }.distinct().singleOrNull()

    fun saveBatch(
        rows: List<ReviewedTrade>, confirmedDuplicates: Boolean,
        onError: (String) -> Unit, done: () -> Unit
    ) {
        viewModelScope.launch {
            try {
                repo.recordBatch(rows, confirmedDuplicates)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(if (e is IllegalArgumentException) e.message ?: "请重新核对" else "保存失败，整批未入账")
                load()
                return@launch
            }
            val sells = rows.count { it.trade.sell }
            val message = "已记 ${rows.size} 笔 · 买入 ${rows.size - sells} 笔，卖出 $sells 笔"
            load()
            toast(message)
            done()
            updateDividendHistory(rows.filterNot { it.trade.sell }.map { it.trade.code })
        }
    }

    fun saveTrade(
        trade: TradeInput, allowNew: Boolean = false, allowDuplicate: Boolean = true,
        onError: (String) -> Unit = ::toast, done: (Double) -> Unit
    ) {
        viewModelScope.launch {
            val realized = try {
                repo.recordTrade(trade, allowNew, allowDuplicate)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(if (e is IllegalArgumentException) e.message ?: "请核对成交信息" else "保存失败，请重试")
                return@launch
            }
            load()
            done(realized)
            if (!trade.sell) updateDividendHistory(listOf(trade.code))
        }
    }

    suspend fun previewDeleteTrade(t: com.zangu.ledger.data.local.TradeEntity) = repo.previewDeleteTrade(t)

    fun deleteTrade(preview: com.zangu.ledger.data.repo.TradeRemoval, keepHolding: Boolean,
                    complete: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                scheduler.changingLedger { repo.deleteTrade(preview, keepHolding) }
                load()
                complete(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                load()
                complete(if (e is IllegalArgumentException) e.message ?: "请重新核对这笔流水" else "删除失败，请稍后再试")
            }
        }
    }

    fun updateItem(item: LedgerItem, edited: LedgerItem, done: () -> Unit = {}) {
        viewModelScope.launch {
            val saved = repo.editHolding(item, edited)
            load()
            if (!saved) {
                toast("持仓已变动，请重新打开后编辑")
                return@launch
            }
            done()
            if (edited.addYield > 0 && item.addYield != edited.addYield) updateDividendHistory(listOf(item.code))
        }
    }

    /** 填 6 位代码后自动补名称与现价（网页版 fiCode.blur 的行为） */
    fun fillByCode(code: String, done: (String, Double) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val market = Exchange.market(code)
            val q = runCatching { App.instance.sources.quoteOne(code, market) }.getOrNull()
            if (isActive && Exchange.from(code) == state.value.exchange) done(q?.name.orEmpty(), q?.price ?: 0.0)
        }
    }

    /** 新增持仓时按名称联想（只回名称/代码，不补行情、不污染候选列表） */
    private var nameSearchJob: kotlinx.coroutines.Job? = null

    fun searchNames(keyword: String, done: (List<com.zangu.ledger.domain.model.Candidate>) -> Unit) {
        nameSearchJob?.cancel()
        val q = keyword.trim()
        if (q.length < 2 && state.value.exchange != Exchange.US || q.isEmpty()) {
            done(emptyList())
            return
        }
        nameSearchJob = viewModelScope.launch {
            val list = runCatching {
                com.zangu.ledger.data.remote.StockSearch.search(q, state.value.exchange)
            }.getOrDefault(emptyList())
            if (!isActive) return@launch
            done(list)
        }
    }

    /** 新增持仓（网页版 openItemForm 的新增分支） */
    fun createItem(
        code: String, name: String, market: Int, shares: Double, cost: Double,
        startDateRaw: String, manualPrice: Double?, target: Double, addShares: Double,
        planEvery: Int, note: String, addYield: Double, done: () -> Unit = {}
    ) {
        val startDate = com.zangu.ledger.ui.Fmt.date(startDateRaw)
        viewModelScope.launch {
            val id = "it_" + code + "_" + System.currentTimeMillis()
            val lots = if (shares > 0) listOf(LotEntity(id, startDate, shares)) else emptyList()
            val added = App.instance.db.withTransaction {
                if (App.instance.db.itemDao().byCode(code).isNotEmpty()) return@withTransaction false
                repo.deleteWatch(code)
                repo.saveItem(
                    ItemEntity(
                        id = id, code = code, market = market, name = name.ifBlank { code },
                        shares = shares, cost = cost, manualPrice = manualPrice,
                        targetShares = target, addShares = addShares, note = note,
                        startDate = startDate, planEvery = planEvery, addYield = addYield
                    ), lots
                )
                true
            }
            if (!added) {
                toast("已有该持仓，请通过加仓记录买入")
                load()
                return@launch
            }
            log("添加持仓 ${name.ifBlank { code }} ${Fmt.shares(shares)} 股 @${Fmt.price(cost)}")
            load(); done()
            updateDividendHistory(listOf(code))
        }
    }

    /**
     * 自动记分红（持仓后派息默认入账，不弹窗不通知）。
     * 只在买入日之后、且没记过的才写入。
     */
    fun autoRecordDividends(silent: Boolean = true, done: (String) -> Unit = {}) {
        viewModelScope.launch {
            val n = runCatching { repo.autoRecordDividends() }
                .onFailure { android.util.Log.w("Zangu", "自动记分红失败: ${it.message}") }
                .getOrDefault(0)
            if (n > 0) {
                android.util.Log.d("Zangu", "自动记入 $n 笔分红")
                load()
            }
            if (!silent || n > 0) done(if (n > 0) "已自动记入 $n 笔分红" else "没有新的派息可入账")
        }
    }

    private val exchange = JsonExchangeImpl(App.instance.db, BuildConfig.VERSION_NAME)

    private fun backupTask(label: String, task: suspend () -> Unit) {
        if (_state.value.backupProgress != null) return
        _state.value = _state.value.copy(backupProgress = label, backupPreview = null)
        viewModelScope.launch {
            try {
                task()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(if (e is IllegalArgumentException) e.message ?: "备份内容有误"
                    else if (e is org.json.JSONException) "文件不是有效的账本备份"
                    else "操作失败，请检查文件和可用空间")
            } finally {
                _state.value = _state.value.copy(backupProgress = null)
            }
        }
    }

    fun exportBackup(uri: Uri) = backupTask("正在导出备份…") {
        withContext(Dispatchers.IO) {
            val bytes = exchange.export(ExchangeFormat.JSON_V1)
            val stream = requireNotNull(App.instance.contentResolver.openOutputStream(uri, "wt")) { "文件无法写入" }
            stream.use { it.write(bytes) }
        }
        toast("备份已导出，包含成交流水")
    }

    fun previewBackup(uri: Uri) = backupTask("正在校验备份…") {
        val preview = withContext(Dispatchers.IO) {
            val stream = requireNotNull(App.instance.contentResolver.openInputStream(uri)) { "读不到文件" }
            val bytes = stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val block = ByteArray(16384)
                while (true) {
                    val n = input.read(block)
                    if (n < 0) break
                    require(out.size() + n <= 16 * 1024 * 1024) { "文件超过 16 MB，请检查是否为账本备份" }
                    out.write(block, 0, n)
                }
                out.toByteArray()
            }
            BackupReader.parse(bytes)
        }
        _state.value = _state.value.copy(backupPreview = preview)
    }

    fun cancelRestore() { _state.value = _state.value.copy(backupPreview = null) }

    fun confirmRestore() {
        val backup = _state.value.backupPreview ?: return
        backupTask("正在恢复账本…") {
            val result = scheduler.changingLedger { exchange.restore(backup) }
            val message = "已恢复 ${result.items} 只持仓、${result.dividends} 笔分红" +
                (result.trades?.let { "、$it 笔成交" } ?: "，原流水已保留")
            log(message)
            load()
            toast(message)
        }
    }

    /** 用户在设置页明确确认清空时，连同旧成交流水一起清空。 */
    fun resetAll(done: () -> Unit = {}) {
        viewModelScope.launch {
            val db = App.instance.db
            scheduler.changingLedger { db.withTransaction {
                db.notifyLogDao().clear()
                db.itemDao().clear()
                db.lotDao().clear()
                db.watchDao().clear()
                db.dividendDao().clear()
                db.divHistDao().clear()
                db.quoteDao().clear()
                db.opLogDao().clear()
                db.tradeDao().clear()
                db.cfgDao().put(com.zangu.ledger.data.local.CfgEntity())
            } }
            App.instance.tombstones.clear()
            load(); done()
        }
    }

    fun setThreshold(id: String, code: String, watch: Boolean, threshold: Double) {
        viewModelScope.launch {
            val ok = repo.setThreshold(id, code, watch, threshold)
            load()
            toast(when {
                !ok -> "标的已变动，请重新选择"
                threshold == 0.0 -> "已关闭该标的提醒"
                else -> "已设为 ≥${Fmt.threshold(threshold)}%"
            })
            if (ok && threshold > 0) updateDividendHistory(listOf(code))
        }
    }

    private suspend fun updateDividendHistory(codes: List<String>) {
        var updated = false
        for (code in codes.distinct()) {
            if (_state.value.divHist[code].isNullOrEmpty()) {
                val count = runCatching { repo.syncDivHist(code) }.getOrDefault(0)
                if (count > 0) updated = true
            }
        }
        if (updated) load()
    }

    // ---------- 写入：观望 ----------
    fun saveWatch(w: com.zangu.ledger.data.local.WatchEntity, done: () -> Unit = {}) {
        viewModelScope.launch { repo.saveWatch(w); load(); done() }
    }

    fun deleteWatch(code: String, done: () -> Unit = {}) {
        viewModelScope.launch { repo.deleteWatch(code); load(); done() }
    }

    // ---------- 写入：分红 ----------
    fun saveDividends(list: List<com.zangu.ledger.data.local.DividendEntity>, done: () -> Unit = {}) {
        viewModelScope.launch { repo.saveDividends(list); load(); done() }
    }

    /**
     * 删除一笔分红。同时记下墓碑：否则下次启动 / 拉取时，这条会被自动入账按估值补回来。
     */
    fun deleteDividend(d: Dividend, done: () -> Unit = {}) {
        viewModelScope.launch {
            App.instance.db.dividendDao().delete(d.id)
            App.instance.tombstones.add(
                com.zangu.ledger.data.local.DividendTombstones.keysOf(d.id, d.code, d.exDate, d.payDate)
            )
            load(); done()
        }
    }

    /**
     * 编辑一笔分红（对齐网页版 editDiv）：到账日、每股派息、计息股数、税率、除权日都可改，
     * 税后净额按 每股 × 股数 ×（1 - 税率）重算。id / 标的 / 来源不变。
     */
    fun updateDividend(
        d: Dividend, payDate: String, exDate: String, perShare: Double,
        shares: Double, taxRate: Double, done: () -> Unit = {}
    ) {
        if (perShare <= 0 || shares <= 0 || payDate.isBlank()) return
        viewModelScope.launch {
            repo.saveDividends(listOf(
                com.zangu.ledger.data.local.DividendEntity(
                    id = d.id, code = d.code, name = d.name,
                    exDate = exDate, payDate = payDate,
                    perShare = perShare, shares = shares, taxRate = taxRate,
                    net = perShare * shares * (1 - taxRate / 100), source = d.source
                )
            ))
            load(); done()
        }
    }

    /** 同步派息史：让股息率用真实派息算（网页版同功能） */
    fun syncDivHist(done: (String) -> Unit = {}) {
        viewModelScope.launch {
            var total = 0
            val codes = (state.value.items.map { it.code } + state.value.watch.map { it.code }).distinct()
            codes.forEach { c -> total += runCatching { repo.syncDivHist(c) }.getOrDefault(0) }
            load()
            done(if (total > 0) "已同步 $total 条派息记录" else "没取到派息数据，检查网络")
        }
    }

    fun addDividend(
        code: String, name: String, payDate: String, perShare: Double,
        shares: Double, taxRate: Double, done: () -> Unit = {}
    ) {
        if (perShare <= 0 || shares <= 0 || payDate.isBlank()) return
        viewModelScope.launch {
            val net = perShare * shares * (1 - taxRate / 100)
            repo.saveDividends(listOf(
                com.zangu.ledger.data.local.DividendEntity(
                    id = "d_" + code + "_" + payDate + "_" + System.currentTimeMillis(),
                    code = code, name = name, exDate = payDate, payDate = payDate,
                    perShare = perShare, shares = shares, taxRate = taxRate,
                    net = net, source = "manual"
                )
            ))
            load(); done()
        }
    }

    // ---------- 搜索 & 添加观望（S6） ----------
    private var searchJob: kotlinx.coroutines.Job? = null

    fun search(keyword: String) {
        _state.value = _state.value.copy(searchKeyword = keyword, searching = true)
        searchJob?.cancel()
        if (keyword.isBlank()) {
            _state.value = _state.value.copy(candidates = emptyList(), searching = false)
            return
        }
        searchJob = viewModelScope.launch {
            val list = runCatching { com.zangu.ledger.data.remote.StockSearch.search(keyword, state.value.exchange) }.getOrDefault(emptyList())
            if (!kotlinx.coroutines.currentCoroutineContext().isActive || _state.value.searchKeyword != keyword) return@launch      // 丢弃过期结果
            _state.value = _state.value.copy(candidates = list.map { it.copy(loading = true) }, searching = false)
            enrichCandidates(list.map { it.code }, keyword)
        }
    }

    /** 补候选的现价与股息率：先批量拉行情，再逐只拉派息史（与网页版顺序一致） */
    private suspend fun enrichCandidates(codes: List<String>, keyword: String) {
        if (codes.isEmpty()) return
        val pairs = codes.map { c ->
            val m = Exchange.market(c)
            c to m
        }
        runCatching { App.instance.sources.quotes(pairs) }.getOrNull()?.let { got ->
            if (!kotlinx.coroutines.currentCoroutineContext().isActive || _state.value.searchKeyword != keyword) return
            _state.value = _state.value.copy(candidates = _state.value.candidates.map { c ->
                got[c.code]?.let { q -> c.copy(price = q.price) } ?: c
            })
        }
        for (code in codes) {
            runCatching { App.instance.repo.syncDivHist(code) }
            // 观望股不在持仓表里，不能用 statsOf（它只查 item 表）；改用 dpsOf
            val dps = runCatching { App.instance.repo.dpsOf(code) }.getOrDefault(0.0)
            if (!kotlinx.coroutines.currentCoroutineContext().isActive || _state.value.searchKeyword != keyword) return
            _state.value = _state.value.copy(candidates = _state.value.candidates.map { c ->
                if (c.code == code) c.copy(dps = dps, loading = false) else c
            })
        }
    }

    fun toggleCandidate(code: String) {
        val sel = _state.value.selectedCodes.toMutableSet()
        if (!sel.add(code)) sel.remove(code)
        _state.value = _state.value.copy(
            selectedCodes = sel,
            candidates = _state.value.candidates.map { it.copy(selected = sel.contains(it.code)) }
        )
    }

    /** 批量加入观望：阈值统一应用；已在持仓/观望的跳过 */
    fun addWatchSelected(threshold: Double, done: (String) -> Unit = {}) {
        val sel = _state.value.selectedCodes
        if (sel.isEmpty()) return
        viewModelScope.launch {
            val existItems = repo.loadItems().map { it.code }.toSet()
            val existWatch = repo.loadWatch().map { it.code }.toSet()
            val added = mutableListOf<String>()
            var n = 0
            _state.value.candidates.filter { it.code in sel }.forEach { c ->
                if (c.code in existItems || c.code in existWatch) return@forEach
                repo.saveWatch(
                    com.zangu.ledger.data.local.WatchEntity(
                        id = "w_" + c.code, code = c.code, market = c.market,
                        name = c.name, addYield = threshold, note = "", manualPrice = null
                    )
                )
                n++
                added += c.code
            }
            _state.value = _state.value.copy(selectedCodes = emptySet(), searchKeyword = "", candidates = emptyList())
            load()
            done(if (n > 0) "已加入观望 $n 只" else "选中的都已在持仓或观望里了")
            updateDividendHistory(added)
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _state.value = _state.value.copy(searchKeyword = "", candidates = emptyList(), searching = false, selectedCodes = emptySet())
    }

    // ---------- 配置 ----------
    fun saveCfg(monthGoal: Double? = null, annualExpense: Double? = null, taxDefault: Double? = null) {
        val board = state.value.exchange
        viewModelScope.launch {
            App.instance.db.withTransaction {
                val c = repo.cfg()
                val cfg = c.forMarket(board)
                repo.saveCfg(c.withMarket(board, cfg.copy(
                    monthGoal = monthGoal ?: cfg.monthGoal,
                    annualExpense = annualExpense ?: cfg.annualExpense,
                    taxDefault = taxDefault ?: cfg.taxDefault
                )))
            }
            load()
        }
    }

    // ---------- 排序 ----------
    fun reorder(codes: List<String>) {
        viewModelScope.launch { repo.reorder(codes); load() }
    }
}
