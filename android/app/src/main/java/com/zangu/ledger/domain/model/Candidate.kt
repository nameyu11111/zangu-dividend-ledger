package com.zangu.ledger.domain.model

/**
 * 搜索候选（添加观望用）。
 * price / dps 由异步补全填充，补全前 loading = true。
 */
data class Candidate(
    val code: String,
    val market: Int,
    val name: String,
    val typeLabel: String,
    val price: Double = 0.0,
    val dps: Double = 0.0,
    val loading: Boolean = false,
    val selected: Boolean = false
) {
    val yieldOnPrice: Double? get() = if (price > 0 && dps > 0) dps / price else null
}
