package com.zangu.ledger.data.notify

import com.zangu.ledger.domain.model.YieldHit
import com.zangu.ledger.domain.notify.CheckScheduler

/**
 * 【方案2 · 预留，尚未启用】后台定时检查。
 *
 * 为什么现在留这个空壳而不是之后再加：
 * 让 ui 层从现在起只依赖 CheckScheduler 接口，将来切到方案2 时不用回头改界面代码。
 *
 * 实现时的注意事项（已踩过的坑，按此执行）：
 * 1. WorkManager 最小周期 15 分钟，日级检查用 setExpedited 不适用；建议用
 *    PeriodicWorkRequest(24h) + flex，或 AlarmManager.setExactAndAllowWhileIdle。
 * 2. Android 12+ 精确闹钟需 SCHEDULE_EXACT_ALARM 权限（用户在系统设置里给）。
 * 3. 小米澎湃 OS 必须引导用户开三项：自启动、后台运行、电池「不优化」，
 *    否则任务会在几小时后静默失效（不是代码问题）。
 * 4. 提醒要带去重：同一天同一代码只提醒一次，存 Room 的 notify_log 表。
 * 5. 后台拉行情失败要静默重试，不要弹「网络错误」打扰用户。
 */
class PeriodicCheck(
    private val loadHits: suspend () -> List<YieldHit>
) : CheckScheduler {

    override suspend fun runCheckNow(): List<YieldHit> = loadHits()

    override fun enablePeriodic() {
        // TODO(方案2): 注册 WorkManager / AlarmManager 周期任务
    }

    override fun disablePeriodic() {
        // TODO(方案2): 取消已注册的周期任务
    }

    override val isPeriodicEnabled: Boolean get() = false
}
