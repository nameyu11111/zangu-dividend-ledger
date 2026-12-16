package com.zangu.ledger.data.notify

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import com.zangu.ledger.data.local.NotifyLogDao
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.YieldHit
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.notify.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.concurrent.TimeUnit

data class CheckState(val at: Long, val message: String, val backgroundAt: Long)

class PeriodicCheck(
    private val context: Context,
    private val repo: LedgerRepo,
    private val sources: DataSourceRegistry,
    private val log: NotifyLogDao,
    private val notifier: Notifier,
    private val clock: () -> Instant = Instant::now
) : CheckScheduler {
    private val prefs = context.getSharedPreferences("ledger_reminders", Context.MODE_PRIVATE)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val delivery = AlertDelivery(log, notifier)
    private val checkLock = Mutex()
    private val revision = java.util.concurrent.atomic.AtomicLong()
    private val _options = MutableStateFlow(AlertOptions(
        enabled = prefs.getBoolean("enabled", true),
        yields = prefs.getBoolean("yields", true),
        dividends = prefs.getBoolean("dividends", true),
        leadDays = prefs.getInt("lead", 7),
        hideDetails = prefs.getBoolean("hide", true),
        usSession = prefs.getBoolean("usSession", false)
    ))
    val options = _options.asStateFlow()
    private val _status = MutableStateFlow(CheckState(
        prefs.getLong("at", 0L), prefs.getString("result", null).orEmpty(), prefs.getLong("background", 0L)))
    val status = _status.asStateFlow()
    val history = log.recent()
    val lastRead = MutableStateFlow(prefs.getLong("read", 0L))

    fun markRead(stamp: Long) {
        if (stamp <= lastRead.value) return
        lastRead.value = stamp
        prefs.edit().putLong("read", stamp).apply()
    }

    fun update(o: AlertOptions) {
        val previous = options.value
        _options.value = o
        prefs.edit().putBoolean("enabled", o.enabled).putBoolean("yields", o.yields)
            .putBoolean("dividends", o.dividends).putBoolean("hide", o.hideDetails)
            .putBoolean("usSession", o.usSession).putInt("lead", o.leadDays).apply()
        if (o != previous) revision.incrementAndGet()
        if (!o.active || (o.hideDetails && !previous.hideDetails) ||
            (!o.yields && previous.yields) || (!o.dividends && previous.dividends)) notifier.cancelAlerts()
        reconcile()
    }

    fun canCheck() = options.value.active && notifier.canNotify()
    fun reconcile() {
        if (canCheck()) enablePeriodic() else disablePeriodic()
    }

    override val isPeriodicEnabled: Boolean
        get() = runCatching { jobs.getPendingJob(JOB_ID) != null }.getOrDefault(false)

    override fun enablePeriodic() {
        if (!canCheck() || isPeriodicEnabled) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ReminderJobService::class.java))
            .setPeriodic(TimeUnit.MINUTES.toMillis(30)).setPersisted(true).build()
        // 调度失败由提醒中心显示实际状态，不把它当成权限已开。
        runCatching { jobs.schedule(job) }
    }

    override fun disablePeriodic() {
        if (isPeriodicEnabled) runCatching { jobs.cancel(JOB_ID) }
    }

    override suspend fun runCheckNow(): List<YieldHit> = check(background = false)
    suspend fun checkBackground() { check(background = true) }

    private fun report(message: String, background: Boolean) {
        val now = clock().toEpochMilli()
        val bg = if (background) now else status.value.backgroundAt
        _status.value = CheckState(now, message, bg)
        prefs.edit().putLong("at", now).putLong("background", bg).putString("result", message).apply()
    }

    /** 网络阶段不持有账本锁。仅拉取需要检查、当日尚未推送的代码。 */
    private suspend fun fetchMarket(now: Instant): Map<String, com.zangu.ledger.domain.model.Quote> {
        if (!options.value.yields) return emptyMap()
        val sent = log.since(ReminderPolicy.day(now).minusDays(1).toString()).mapTo(hashSetOf()) { AlertKey(it.code, it.date) }
        val targets = (repo.loadItems().filter { it.isHolding && it.addYield > 0 }.map { it.code to it.market } +
            repo.loadWatch().filter { it.addYield > 0 }.map { it.code to it.market })
            .distinctBy { it.first }.filter { (code, _) ->
                ReminderPolicy.allowed(options.value, now, Exchange.from(code)) &&
                    AlertKey(code, ReminderPolicy.tradingDay(code, now)) !in sent
            }
        if (targets.isEmpty() || !canCheck()) return emptyMap()
        return withTimeoutOrNull(35_000L) {
            sources.quotes(targets) { ReminderPolicy.fresh(it, clock()) }
        }.orEmpty()
    }

    /** 发送前重新读取设置、持仓和账本，避免断网、清仓或修改阈值后误报。 */
    private suspend fun check(background: Boolean): List<YieldHit> = withContext(Dispatchers.IO) {
        val revisionAtStart = revision.get()
        try {
            if (!canCheck()) return@withContext if (background) emptyList() else repo.hits()
            val start = clock()
            if (ReminderPolicy.quiet(start) && !ReminderPolicy.allowed(options.value, start, Exchange.US)) {
                report("静默时段，暂不推送", background)
                return@withContext if (background) emptyList() else repo.hits()
            }
            val remote = if (background) fetchMarket(start) else null
            checkLock.withLock {
                currentCoroutineContext().ensureActive()
                if (revisionAtStart != revision.get() || !canCheck()) return@withLock emptyList()
                val config = options.value
                val items = repo.loadItems()
                val watch = repo.loadWatch()
                val quotes = remote ?: repo.loadQuotes()
                val divs = repo.loadDividends()
                val hist = repo.loadDivHist()
                val now = clock()
                val date = ReminderPolicy.day(now)
                val today = date.toString()
                val sent = log.since(date.minusDays(1).toString()).mapTo(hashSetOf()) { AlertKey(it.code, it.date) }
                val groups = ReminderPolicy.groups(config, now, items, watch, quotes, divs, hist, sent)
                val count = if (revisionAtStart == revision.get() && canCheck()) {
                    delivery.dispatch(groups, today, now.toEpochMilli()) { options.value }
                } else 0
                if (background) log.purgeBefore(date.minusDays(30).toString())
                val unavailable = config.yields &&
                    (items.filter { it.isHolding && it.addYield > 0 }.map { it.code } +
                        watch.filter { it.addYield > 0 }.map { it.code }).any {
                        ReminderPolicy.allowed(config, now, Exchange.from(it)) &&
                            AlertKey(it, ReminderPolicy.tradingDay(it, now)) !in sent && !ReminderPolicy.fresh(quotes[it], now)
                    }
                if (revisionAtStart == revision.get()) report(when {
                    count > 0 && unavailable -> "已提醒 $count 项，跳过未更新行情"
                    count > 0 -> "已提醒 $count 项"
                    unavailable -> "行情未更新，已跳过"
                    ReminderPolicy.quiet(now) && !ReminderPolicy.allowed(config, now, Exchange.US) -> "静默时段，暂不推送"
                    else -> "暂无新提醒"
                }, background)
                if (background) emptyList()
                else com.zangu.ledger.domain.calc.Calc.yieldHits(items, watch, quotes, divs, hist)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (revisionAtStart == revision.get()) report("本次检查未完成，稍后重试", background)
            emptyList()
        }
    }

    /** 避免旧账本尚在检查，恢复后才推送。 */
    suspend fun <T> changingLedger(change: suspend () -> T): T = checkLock.withLock {
        val result = change()
        revision.incrementAndGet()
        notifier.cancelAlerts()
        _status.value = CheckState(0, "", 0)
        prefs.edit().remove("at").remove("background").remove("result").apply()
        result
    }

    companion object { const val JOB_ID = 29001 }
}
