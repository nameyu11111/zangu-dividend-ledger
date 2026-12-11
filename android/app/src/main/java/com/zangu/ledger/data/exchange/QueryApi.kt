package com.zangu.ledger.data.exchange

/**
 * 只读查询接口：给「其他软件 / 脚本 / 大模型分析」用。
 *
 * 设计约束（重要）：
 * - 只返回稳定 DTO，**不要**直接暴露 Room Entity，否则改表结构会连带破坏外部集成；
 * - 不返回任何 UI 状态（滚动位置、展开项、动画状态），保证对外契约干净；
 * - 字段只增不减；要删字段先升 schemaVersion 并保留一个版本的兼容期。
 */
interface QueryApi {

    /** 组合汇总（一个事务内取数，保证口径一致） */
    suspend fun summary(): SummaryDto

    /** 全部持仓明细（已算好派生指标） */
    suspend fun holdings(): List<HoldingDto>

    /** 阈值监控列表（持仓 + 观望） */
    suspend fun watchlist(): List<WatchDto>

    /** 指定年份的分红明细 */
    suspend fun dividends(year: Int?): List<DividendDto>

    /**
     * 纯文本摘要：给大模型/通知用的紧凑结构化描述。
     * 保持「一行一条、无 HTML、无 emoji」，方便外部直接拼提示词。
     */
    suspend fun summaryText(): String
}

data class SummaryDto(
    val totalMarketValue: Double,
    val totalCost: Double,
    val pnl: Double,
    val pnlPct: Double?,
    val annualIncomeNet: Double,
    val paidThisYear: Double,
    val holdingCount: Int,
    val watchCount: Int,
    val quoteDate: String?
)

data class HoldingDto(
    val code: String,
    val name: String,
    val shares: Double,
    val cost: Double,
    val price: Double,
    val priceSource: String,
    val yieldOnPrice: Double?,
    val yieldOnCost: Double?,
    val annualIncomeNet: Double,
    val progress: Double?,
    val threshold: Double
)

data class WatchDto(
    val code: String,
    val name: String,
    val price: Double,
    val yieldOnPrice: Double?,
    val threshold: Double
)

data class DividendDto(
    val code: String,
    val name: String,
    val payDate: String,
    val perShare: Double,
    val shares: Double,
    val net: Double
)
