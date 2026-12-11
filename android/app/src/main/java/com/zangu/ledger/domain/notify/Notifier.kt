package com.zangu.ledger.domain.notify

import com.zangu.ledger.domain.model.YieldHit

/**
 * 通知出口的唯一抽象。
 * ui 层只调这里，不关心是系统通知、Toast 还是日志。
 * 方案2 加后台定时后，本接口不变。
 */
interface Notifier {
    /** 达到阈值时提醒。hits 为空表示无需提醒。 */
    fun notifyHits(hits: List<YieldHit>)

    /** 单条自定义文案（用于「已刷新行情」「导入成功」这类轻提示，可视情况走 Toast）。 */
    fun notifyText(title: String, body: String)
}
