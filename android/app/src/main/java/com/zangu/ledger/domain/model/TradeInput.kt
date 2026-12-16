package com.zangu.ledger.domain.model

/** 已核对的成交。手工录入和截图录入共用记账规则。 */
data class TradeInput(
    val code: String, val name: String, val market: Int, val sell: Boolean,
    val price: Double, val qty: Double, val date: String, val fee: Double,
    val executionTime: String? = null
) {
    val side get() = if (sell) "sell" else "buy"
    val net get() = price * qty + if (sell) -fee else fee
}
