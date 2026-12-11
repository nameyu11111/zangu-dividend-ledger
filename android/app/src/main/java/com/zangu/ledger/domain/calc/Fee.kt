package com.zangu.ledger.domain.calc

import kotlin.math.max

/**
 * A 股交易费用估算 —— 按用户实际券商费率（2026-12-10 确认）：
 *
 * | 品种 | 佣金 | 印花税（仅卖出） | 过户费 |
 * |------|------|------------------|--------|
 * | 股票 | 万 0.841，最低 5 元 | 千 1 | 成交额 × 0.001% |
 * | ETF  | 万 0.5，最低 5 元   | 免   | 免 |
 *
 * 这里只是给个默认值，用户可以随时改；改过之后不会被自动覆盖。
 */
object Fee {
    /** 股票佣金率：万分之 0.841 */
    const val STOCK_COMMISSION_RATE = 0.0000841
    /** ETF 佣金率：万分之 0.5 */
    const val ETF_COMMISSION_RATE = 0.00005
    const val MIN_COMMISSION = 5.0
    /** 印花税：卖出千分之 1（仅股票） */
    const val STAMP_TAX_RATE = 0.001
    /** 过户费：成交额 0.001%（仅股票） */
    const val TRANSFER_RATE = 0.00001

    /**
     * 按代码判断是不是 ETF / LOF（免印花税）。
     * 沪市 5 开头（510/511/512/515/588…）、深市 15/16/18 开头。
     */
    fun isEtf(code: String): Boolean =
        code.startsWith("5") ||
                code.startsWith("15") || code.startsWith("16") || code.startsWith("18")

    fun estimate(amount: Double, isSell: Boolean, isEtf: Boolean): Double {
        if (amount <= 0) return 0.0
        val rate = if (isEtf) ETF_COMMISSION_RATE else STOCK_COMMISSION_RATE
        val commission = max(MIN_COMMISSION, amount * rate)
        if (isEtf) return round2(commission)     // ETF：只有佣金
        val transfer = amount * TRANSFER_RATE
        val stamp = if (isSell) amount * STAMP_TAX_RATE else 0.0
        return round2(commission + transfer + stamp)
    }

    fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}
