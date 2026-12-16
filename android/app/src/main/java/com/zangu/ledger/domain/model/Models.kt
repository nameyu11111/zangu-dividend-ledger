package com.zangu.ledger.domain.model

/**
 * 领域模型：与网页版 localStorage 里 zangu_v1 的结构一一对应。
 * 字段命名刻意保持一致，便于 LegacyImporter 做无损导入、以及未来双向互通。
 */

/** 持仓批次（web: items[].lots[]）—— 红利税按各批次持有天数分档要用 */
data class Lot(val date: String, val qty: Double)

/** 持仓标的（web: items[]） */
data class LedgerItem(
    val id: String,
    val code: String,
    val market: Int,              // 1=沪/北, 0=深
    val name: String,
    val shares: Double,
    val cost: Double,
    val manualPrice: Double?,     // web: price（手动兜底价）
    val targetShares: Double,
    val addShares: Double,        // 每次攒多少股
    val note: String,
    val startDate: String,
    val planEvery: Int,           // 每 N 个月
    val addYield: Double,         // 加仓阈值（%）
    val lots: List<Lot>,
    val estimatedTax: Double = 0.0
) {
    val isHolding: Boolean get() = shares > 0
}

/** 观望标的（web: watch[]）—— 只盯阈值，不进持仓统计 */
data class WatchItem(
    val id: String,
    val code: String,
    val market: Int,
    val name: String,
    val addYield: Double,
    val note: String,
    val manualPrice: Double?
)

/** 一笔分红（web: divs[]） */
data class Dividend(
    val id: String,
    val code: String,
    val name: String,
    val exDate: String,
    val payDate: String,
    val perShare: Double,
    val shares: Double,
    val taxRate: Double,
    val net: Double,
    val source: String = "manual"
)

/** 全局配置（web: cfg） */
data class Cfg(
    val annualExpense: Double = 0.0,
    val monthGoal: Double = 0.0,
    val yearGoal: Double = 0.0,
    val taxDefault: Double = 0.0,
    val yieldOrder: List<String> = emptyList()   // 阈值区手动排序
)

/** 行情（对应 web 的 quotes[code]） */
data class Quote(
    val code: String,
    val price: Double,
    val prevClose: Double?,
    val chgPct: Double?,
    val name: String?,
    val date: String?,             // yyyy-MM-dd
    /** 行情时间戳（毫秒），来自交易所/接口，不是本地抓取时间 */
    val tradeTime: Long = 0L
)
