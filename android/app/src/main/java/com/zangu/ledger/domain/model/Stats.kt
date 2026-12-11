package com.zangu.ledger.domain.model

/** 单个标的的派生指标（web: stats(it) 的产物） */
data class ItemStats(
    val price: Double,
    val priceSource: String,      // 行情 / 手动 / 按成本
    val chgPct: Double?,
    val marketValue: Double,
    val costValue: Double,
    val pnl: Double,
    val pnlPct: Double?,
    val dps: Double,              // 每股年派息
    val yieldOnCost: Double?,     // 成本股息率
    val yieldOnPrice: Double?,    // 现价股息率
    val paidThisYear: Double,
    val paidTotal: Double,
    val holdDays: Int?,
    val progress: Double?,        // 目标进度 0..1
    val annualIncome: Double,
    val annualIncomeNet: Double,
    val dayPnl: Double?
)

/** 组合汇总（web: totals()） */
data class Totals(
    val marketValue: Double,
    val costValue: Double,
    val pnl: Double,
    val pnlPct: Double?,
    val dayPnl: Double?,
    val dayQuoteDate: String?,
    val annualIncome: Double,
    val annualIncomeNet: Double,
    val paidThisYear: Double,
    val paidLast365: Double,
    val paidAll: Double
)
