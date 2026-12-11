package com.zangu.ledger.domain.notify

/**
 * 权限与系统能力探测。
 * 方案1 只需要通知权限；方案2 才需要精确闹钟 / 忽略电池优化。
 * 现在就把口子留好，避免后面改一堆调用点。
 */
interface PermissionGate {
    fun hasNotificationPermission(): Boolean
    /** 方案2 预留：精确闹钟权限（Android 12+ SCHEDULE_EXACT_ALARM）。方案1 恒 false。 */
    fun hasExactAlarmPermission(): Boolean
    /** 方案2 预留：是否已加入电池优化白名单（国产 ROM 关键）。方案1 恒 false。 */
    fun isIgnoringBatteryOptimizations(): Boolean
}
