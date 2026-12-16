package com.zangu.ledger.domain.notify

import com.zangu.ledger.domain.model.YieldHit

/** 前台刷新及后台提醒的统一入口。 */
interface CheckScheduler {
    suspend fun runCheckNow(): List<YieldHit>
    fun enablePeriodic()
    fun disablePeriodic()
    val isPeriodicEnabled: Boolean
}
