package com.zangu.ledger.data.notify

import com.zangu.ledger.data.local.NotifyLogDao
import com.zangu.ledger.data.local.NotifyLogEntity
import com.zangu.ledger.domain.notify.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 前台刷新和系统任务共用一次提交。组内多只股票仅响一次，未获权限时不消耗提醒。 */
internal class AlertDelivery(private val log: NotifyLogDao, private val notifier: Notifier) {
    private val lock = Mutex()

    suspend fun dispatch(
        groups: List<AlertGroup>, today: String, stamp: Long, options: () -> AlertOptions
    ): Int = lock.withLock {
        if (groups.isEmpty()) return@withLock 0
        val existing = log.since(java.time.LocalDate.parse(today).minusDays(1).toString()).mapTo(hashSetOf()) { AlertKey(it.code, it.date) }
        var count = 0
        for (group in groups) {
            currentCoroutineContext().ensureActive()
            val config = options()
            if (!config.enabled || !(if (group.forecast) config.dividends else config.yields)) continue
            val eligible = group.events.distinctBy { it.key }.filterNot { it.key in existing }
            if (eligible.isEmpty() || !notifier.canNotify()) continue
            if (notifier.post(group.copy(events = eligible), config.hideDetails)) {
                // 系统已接收通知后，即便后台任务在这一刻被停止，也要完成本次去重记录。
                withContext(NonCancellable) {
                    log.upsertAll(eligible.map {
                        existing.add(it.key)
                        NotifyLogEntity(it.key.code, it.key.date, it.ratio, stamp)
                    })
                }
                count += eligible.size
            }
        }
        count
    }
}
