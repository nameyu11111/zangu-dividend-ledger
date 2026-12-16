package com.zangu.ledger.domain.notify

/** Android 13 起需要运行时通知授权。周期检查使用系统 JobScheduler。 */
interface PermissionGate {
    fun hasNotificationPermission(): Boolean
}
