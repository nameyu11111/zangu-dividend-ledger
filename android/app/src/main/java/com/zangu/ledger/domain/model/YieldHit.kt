package com.zangu.ledger.domain.model

/**
 * 一条「达到加仓条件」的记录。持仓股与观望股共用。
 * @param isWatch true = 观望（未持仓），false = 已持仓
 * @param currentYield 现价股息率（小数，0.052 表示 5.2%）
 */
data class YieldHit(
    val code: String,
    val name: String,
    val price: Double,
    val dps: Double,
    val currentYield: Double,
    val threshold: Double,
    val isWatch: Boolean
)
