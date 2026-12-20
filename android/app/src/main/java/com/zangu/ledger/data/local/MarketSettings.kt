package com.zangu.ledger.data.local

import com.zangu.ledger.domain.model.Exchange

data class MarketSettings(val monthGoal: Double, val annualExpense: Double, val taxDefault: Double)

fun CfgEntity.forMarket(board: Exchange): MarketSettings = when (board) {
    Exchange.CN -> MarketSettings(monthGoal, annualExpense, taxDefault)
    Exchange.HK -> MarketSettings(hkGoal ?: 0.0, hkExpense ?: 0.0, hkTax ?: 0.0)
    Exchange.US -> MarketSettings(usGoal ?: 0.0, usExpense ?: 0.0, usTax ?: 0.0)
}

fun CfgEntity.withMarket(board: Exchange, v: MarketSettings): CfgEntity = when (board) {
    Exchange.CN -> copy(monthGoal = v.monthGoal, annualExpense = v.annualExpense, taxDefault = v.taxDefault)
    Exchange.HK -> copy(hkGoal = v.monthGoal, hkExpense = v.annualExpense, hkTax = v.taxDefault)
    Exchange.US -> copy(usGoal = v.monthGoal, usExpense = v.annualExpense, usTax = v.taxDefault)
}
