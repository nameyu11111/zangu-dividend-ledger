package com.zangu.ledger.data.notify

import com.zangu.ledger.domain.model.YieldHit
import com.zangu.ledger.domain.notify.CheckScheduler
import com.zangu.ledger.domain.notify.Notifier

/**
 * 【方案1】打开 App 时检查一次。
 *
 * 实现要点：
 * - 不注册任何后台任务，因此不存在被澎湃 OS 杀后台的问题；
 * - 每次进前台/下拉刷新都会重跑，达标即提醒（顶部提示条 + 系统通知双通道）。
 *
 * 方案2 落地时不要改这个类，新增 PeriodicCheck 并替换注入即可。
 */
class OnOpenCheck(
    private val loadHits: suspend () -> List<YieldHit>,
    private val notifier: Notifier
) : CheckScheduler {

    override suspend fun runCheckNow(): List<YieldHit> {
        val hits = loadHits()
        notifier.notifyHits(hits)
        return hits
    }

    // 方案1 不启用后台检查
    override fun enablePeriodic() { /* 方案2：改由 PeriodicCheck 实现 */ }
    override fun disablePeriodic() { }
    override val isPeriodicEnabled: Boolean get() = false
}
