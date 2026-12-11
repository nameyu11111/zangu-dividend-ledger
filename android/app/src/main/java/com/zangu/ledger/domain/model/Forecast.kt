package com.zangu.ledger.domain.model

/** 按「参照日」把各批次股数归到三个红利税档：≤1 个月 / 1 个月~1 年 / 超 1 年（股数） */
data class TaxBuckets(
    val short: Double = 0.0,
    val mid: Double = 0.0,
    val long: Double = 0.0
)

/**
 * 一笔推算出来的派息（对齐网页版 forecast 的输出项）。
 * @param date    推算的派息日 yyyy-MM-dd
 * @param perShare 每股派息（税前）
 * @param gross   税前合计 = perShare × 持股数
 * @param net     税后到手 = perShare ×（短期股数 × 0.8 + 中期 × 0.9 + 长期 × 1）
 * @param buckets 派息日当天的税档股数
 */
data class ForecastEvent(
    val date: String,
    val perShare: Double,
    val gross: Double,
    val net: Double,
    val buckets: TaxBuckets
) {
    val tax: Double get() = gross - net
}

/** 下一笔预估到账（按历史派息节奏推算，不是公告） */
data class UpcomingDividend(
    val code: String,
    val name: String,
    val event: ForecastEvent
)
