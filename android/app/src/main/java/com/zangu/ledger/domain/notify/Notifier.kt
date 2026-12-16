package com.zangu.ledger.domain.notify

/** 系统接受推送后才写入去重记录。 */
interface Notifier {
    fun canNotify(): Boolean
    fun post(group: AlertGroup, hideDetails: Boolean): Boolean
    fun test(): Boolean
    fun cancelAlerts()
}
