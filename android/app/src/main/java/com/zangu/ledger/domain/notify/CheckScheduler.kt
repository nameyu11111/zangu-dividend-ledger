package com.zangu.ledger.domain.notify

import com.zangu.ledger.domain.model.YieldHit

/**
 * 「何时检查行情并提醒」的唯一入口。
 *
 * —— 这是为方案2（后台定时）预留的关键抽象 ——
 * 现状：只实现 OnOpenCheck（打开 App 时检查一次）。
 * 将来：新增 PeriodicCheck 实现（WorkManager / AlarmManager），
 *       在 Application/DI 处替换实现即可，**ui 与 Notifier 层零改动**。
 */
interface CheckScheduler {
    /** 立即检查一次（打开 App、手动刷新时调用）。 */
    suspend fun runCheckNow(): List<YieldHit>

    /** 开启周期性检查。方案1 为空实现；方案2 在此注册定时任务。 */
    fun enablePeriodic()

    /** 关闭周期性检查（用户关掉提醒、或权限被回收时调用）。 */
    fun disablePeriodic()

    /** 当前是否已启用周期检查。方案1 恒为 false。 */
    val isPeriodicEnabled: Boolean
}
