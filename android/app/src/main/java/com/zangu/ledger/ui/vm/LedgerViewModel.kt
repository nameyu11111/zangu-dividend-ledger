package com.zangu.ledger.ui.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zangu.ledger.App
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.domain.calc.Calc
import com.zangu.ledger.domain.calc.MarketHours
import com.zangu.ledger.ui.Fmt
import com.zangu.ledger.domain.model.Dividend
import com.zangu.ledger.domain.model.Lot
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
    val items: List<LedgerItem> = emptyList(),
    val watch: List<WatchItem> = emptyList(),
    val dividends: List<Dividend> = emptyList(),
    /** 标的派息史：算股息率必须用它（用户入账的 dividends 可能为 0 笔） */
    val divHist: Map<String, List<Dividend>> = emptyMap(),
    val quotes: Map<String, Quote> = emptyMap(),
    val totals: Totals = Totals(0.0, 0.0, 0.0, null, null, null, 0.0, 0.0, 0.0, 0.0, 0.0),
    val hits: List<YieldHit> = emptyList(),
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
    private var silentRefreshing = false
    private var lastSilentRefreshAt = 0L

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            // 首次加载：先亮出已有数据（不白屏），再拉最新
            val snap = repo.snapshot()
            _state.value = _state.value.copy(
                items = snap.items,
                watch = snap.watch,
                dividends = snap.dividends,
                divHist = snap.divHist,
                quotes = snap.quotes,
                totals = snap.totals,
                hits = snap.hits,
                monthGoal = snap.cfg.monthGoal,
                annualExpense = snap.cfg.annualExpense,
                taxDefault = snap.cfg.taxDefault,
                quoteDate = snap.quotes.values.mapNotNull { it.date }.maxOrNull(),
                quoteTime = snap.quotes.values.map { it.tradeTime }.maxOrNull() ?: 0L,
                refreshedAt = snap.cfg.quoteTime,
                logs = snap.logs,
                trades = snap.trades,
                loading = false
            )
        }
    }

    /** 刷新行情 + 跑一次阈值检查（方案1：打开时/下拉时） */
    fun refresh(onDone: (String) -> Unit = {}) {
        if (_state.value.refreshing) return
        viewModelScope.launch {
            _state.value = _state.value.copy(refreshing = true)
            val n = runCatching { repo.refreshQuotes() }
                .onFailure { android.util.Log.w("Zangu", "refreshQuotes 失败: ${it.message}") }
                .getOrDefault(0)
            android.util.Log.d("Zangu", "刷新行情拿到 $n 只")
            runCatching {
                val qs = repo.loadQuotes()
                val ts = qs.values.map { it.tradeTime }.maxOrNull() ?: 0L
                android.util.Log.d("Zangu", "行情时间戳=$ts -> " +
                        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(ts)) +
                        " 本地现在=" + java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()))
            }
            // 补拉派息史（缺失的才拉，避免每次全量打接口）
            runCatching {
                repo.loadItems().forEach { repo.syncDivHist(it.code) }
                repo.loadWatch().forEach { repo.syncDivHist(it.code) }
            }
            val hits = runCatching { scheduler.runCheckNow() }.getOrDefault(emptyList())
            load()
            _state.value = _state.value.copy(refreshing = false)
            onDone(if (n > 0) "行情已更新 $n 只" + if (hits.isNotEmpty()) "，${hits.size} 只达阈值" else "" else "行情拉取失败，稍后再试")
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

    /** 静默刷新行情（定时任务用，不弹 toast、不显示刷新中；仅交易时段、最多每分钟一次） */
    fun refreshQuotesSilently() {
        if (!MarketHours.isTrading()) return
        val now = System.currentTimeMillis()
        // 30 秒内不重复：挡住前后台切换造成的重复触发，但不影响「立即刷新后，下个分钟边界再刷」
        if (now - lastSilentRefreshAt < 30_000L) return
        if (silentRefreshing) return
        lastSilentRefreshAt = now
        silentRefreshing = true
        viewModelScope.launch {
            try {
                val n = runCatching { repo.refreshQuotes() }
                    .onFailure { android.util.Log.w("Zangu", "自动刷新行情失败: ${it.message}") }
                    .getOrDefault(0)
                android.util.Log.d("Zangu", "自动刷新行情拿到 $n 只")
                load()
            } finally {
                silentRefreshing = false
            }
        }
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
            App.instance.db.itemDao().delete(id)
            App.instance.db.lotDao().deleteByItem(id)
            load(); done()
        }
    }

    /** 加仓：追加批次 + 重算加权成本（与网页版同一算法） */
    /**
     * 加仓。手续费计入成本（买入总投入 = 成交额 + 费），这样浮动盈亏才准。
     */
    fun addPosition(
        item: LedgerItem, price: Double, qty: Double, dateRaw: String, fee: Double = 0.0,
        done: () -> Unit = {}
    ) {
        if (price <= 0 || qty <= 0) return
        val date = com.zangu.ledger.ui.Fmt.date(dateRaw)
        viewModelScope.launch {
            val amount = price * qty
            val cost = amount + fee.coerceAtLeast(0.0)
            val newShares = item.shares + qty
            val newCost = Calc.costAfterBuy(item.shares, item.cost, price, qty, fee)
            val lots = item.lots.map { LotEntity(item.id, it.date, it.qty) } + LotEntity(item.id, date, qty)
            repo.saveItem(toEntity(item, newShares, newCost), lots)
            App.instance.db.tradeDao().insert(
                com.zangu.ledger.data.local.TradeEntity(
                    code = item.code, name = item.name, side = "buy", date = date,
                    price = price, qty = qty, fee = fee.coerceAtLeast(0.0),
                    netAmount = cost, costPrice = newCost, createdAt = System.currentTimeMillis()
                )
            )
            log("加仓 ${item.name} ${Fmt.shares(qty)} 股 @${Fmt.price(price)}" +
                    if (fee > 0) " 手续费 ${Fmt.money(fee)}" else "")
            load(); done()
        }
    }

    /** 减仓：按比例冲减成本，批次按最早优先扣减（红利税按批次算，先卖老的） */
    /**
     * 减仓。卖出净回款 = 成交额 - 手续费；已实现盈亏 = 净回款 - 卖出股数 × 当前成本价。
     * 成本价不因卖出而变（批次按最早先卖扣减），与网页版一致。
     */
    fun reducePosition(
        item: LedgerItem, price: Double, qty: Double, dateRaw: String, fee: Double = 0.0,
        done: (Double) -> Unit = {}
    ) {
        if (qty <= 0) return
        if (price < 0) return
        val date = com.zangu.ledger.ui.Fmt.date(dateRaw)
        val newShares = (item.shares - qty).coerceAtLeast(0.0)
        viewModelScope.launch {
            var left = qty
            val kept = ArrayList<LotEntity>()
            item.lots.sortedBy { it.date }.forEach { lot ->
                if (left <= 0) { kept.add(LotEntity(item.id, lot.date, lot.qty)); return@forEach }
                val use = minOf(left, lot.qty)
                left -= use
                val remain = lot.qty - use
                if (remain > 0) kept.add(LotEntity(item.id, lot.date, remain))
            }
            repo.saveItem(toEntity(item, newShares, item.cost), kept)

            val amount = price * qty
            val net = amount - fee.coerceAtLeast(0.0)
            val realized = Calc.realizedPnl(price, qty, fee, item.cost)
            App.instance.db.tradeDao().insert(
                com.zangu.ledger.data.local.TradeEntity(
                    code = item.code, name = item.name, side = "sell", date = date,
                    price = price, qty = qty, fee = fee.coerceAtLeast(0.0),
                    netAmount = net, costPrice = item.cost, createdAt = System.currentTimeMillis()
                )
            )
            log("减仓 ${item.name} ${Fmt.shares(qty)} 股 @${Fmt.price(price)}" +
                    if (fee > 0) " 手续费 ${Fmt.money(fee)}" else "")
            load(); done(realized)
        }
    }

    fun updateItem(item: LedgerItem, name: String, cost: Double, target: Double, addYield: Double,
                   note: String, startDateRaw: String, done: () -> Unit = {}) {
        val startDate = com.zangu.ledger.ui.Fmt.date(startDateRaw)
        viewModelScope.launch {
            // 只有一个批次时，改「开始持有日期」要同步改批次日期，
            // 否则红利税档还用老日期算，用户会觉得没生效
            val lots = if (item.lots.size <= 1) {
                item.lots.map { LotEntity(item.id, startDate, it.qty) }
            } else {
                item.lots.map { LotEntity(item.id, it.date, it.qty) }
            }
            repo.saveItem(
                toEntity(item, item.shares, cost).copy(
                    name = name, targetShares = target, addYield = addYield,
                    note = note, startDate = startDate
                ),
                lots
            )
            load(); done()
        }
    }

    private fun toEntity(i: LedgerItem, shares: Double, cost: Double) = ItemEntity(
        id = i.id, code = i.code, market = i.market, name = i.name,
        shares = shares, cost = cost, manualPrice = i.manualPrice,
        targetShares = i.targetShares, addShares = i.addShares,
        note = i.note, startDate = i.startDate, planEvery = i.planEvery, addYield = i.addYield
    )

    /** 填 6 位代码后自动补名称与现价（网页版 fiCode.blur 的行为） */
    fun fillByCode(code: String, done: (String, Double) -> Unit = { _, _ -> }) {
        viewModelScope.launch {
            val market = if (code.firstOrNull() in listOf('6', '5', '9')) 1 else 0
            val q = runCatching { App.instance.sources.quoteOne(code, market) }.getOrNull()
            runCatching { App.instance.repo.syncDivHist(code) }
            done(q?.name ?: code, q?.price ?: 0.0)
        }
    }

    /** 新增持仓时按名称联想（只回名称/代码，不补行情、不污染候选列表） */
    private var nameSearchJob: kotlinx.coroutines.Job? = null

    fun searchNames(keyword: String, done: (List<com.zangu.ledger.domain.model.Candidate>) -> Unit) {
        nameSearchJob?.cancel()
        val q = keyword.trim()
        if (q.length < 2) {
            done(emptyList())
            return
        }
        nameSearchJob = viewModelScope.launch {
            val list = runCatching {
                com.zangu.ledger.data.remote.StockSearch.search(q)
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
            if (repo.loadItems().any { it.code == code }) { done(); return@launch }
            val id = "it_" + code + "_" + System.currentTimeMillis()
            val lots = if (shares > 0) listOf(LotEntity(id, startDate, shares)) else emptyList()
            repo.deleteWatch(code)          // 已转成持仓，从观望表移除
            repo.saveItem(
                ItemEntity(
                    id = id, code = code, market = market, name = name.ifBlank { code },
                    shares = shares, cost = cost, manualPrice = manualPrice,
                    targetShares = target, addShares = addShares, note = note,
                    startDate = startDate, planEvery = planEvery, addYield = addYield
                ),
                lots
            )
            log("添加持仓 ${name.ifBlank { code }} ${Fmt.shares(shares)} 股 @${Fmt.price(cost)}")
            load(); done()
        }
    }

    /**
     * 自动记分红（用户要求：持仓后派息默认入账，不弹窗不通知）。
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

    /** 清空全部数据（网页版 resetAll，导入前/重来用） */
    fun resetAll(done: () -> Unit = {}) {
        viewModelScope.launch {
            App.instance.db.itemDao().clear()
            App.instance.db.lotDao().clear()
            App.instance.db.watchDao().clear()
            App.instance.db.dividendDao().clear()
            App.instance.db.divHistDao().clear()
            App.instance.db.quoteDao().clear()
            App.instance.db.opLogDao().clear()
            App.instance.db.cfgDao().put(com.zangu.ledger.data.local.CfgEntity())
            App.instance.tombstones.clear()
            load(); done()
        }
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
            val codes = (repo.loadItems().map { it.code } + repo.loadWatch().map { it.code }).distinct()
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
            val list = runCatching { com.zangu.ledger.data.remote.StockSearch.search(keyword) }.getOrDefault(emptyList())
            if (_state.value.searchKeyword != keyword) return@launch      // 丢弃过期结果
            _state.value = _state.value.copy(candidates = list.map { it.copy(loading = true) }, searching = false)
            enrichCandidates(list.map { it.code }, keyword)
        }
    }

    /** 补候选的现价与股息率：先批量拉行情，再逐只拉派息史（与网页版顺序一致） */
    private suspend fun enrichCandidates(codes: List<String>, keyword: String) {
        if (codes.isEmpty()) return
        val pairs = codes.map { c ->
            val m = if (c.first() in "659") 1 else 0
            c to m
        }
        runCatching { App.instance.sources.quotes(pairs) }.getOrNull()?.let { got ->
            if (_state.value.searchKeyword != keyword) return
            _state.value = _state.value.copy(candidates = _state.value.candidates.map { c ->
                got[c.code]?.let { q -> c.copy(price = q.price) } ?: c
            })
        }
        for (code in codes) {
            runCatching { App.instance.repo.syncDivHist(code) }
            // 观望股不在持仓表里，不能用 statsOf（它只查 item 表）；改用 dpsOf
            val dps = runCatching { App.instance.repo.dpsOf(code) }.getOrDefault(0.0)
            if (_state.value.searchKeyword != keyword) return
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
            }
            _state.value = _state.value.copy(selectedCodes = emptySet(), searchKeyword = "", candidates = emptyList())
            load()
            done(if (n > 0) "已加入观望 $n 只" else "选中的都已在持仓或观望里了")
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _state.value = _state.value.copy(searchKeyword = "", candidates = emptyList(), searching = false)
    }

    // ---------- 配置 ----------
    fun saveCfg(monthGoal: Double? = null, annualExpense: Double? = null, taxDefault: Double? = null) {
        viewModelScope.launch {
            val c = repo.cfg()
            repo.saveCfg(c.copy(
                monthGoal = monthGoal ?: c.monthGoal,
                annualExpense = annualExpense ?: c.annualExpense,
                taxDefault = taxDefault ?: c.taxDefault
            ))
            load()
        }
    }

    // ---------- 排序 ----------
    fun reorder(codes: List<String>) {
        viewModelScope.launch { repo.reorder(codes); load() }
    }
}
