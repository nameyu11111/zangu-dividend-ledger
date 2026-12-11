package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Quote

/**
 * 行情数据源接口。所有实现必须：失败抛异常（由 Registry 决定降级），不返回假数据。
 * 新增数据源：实现本接口 → 在 DataSourceRegistry 注册，上层零改动。
 */
interface MarketDataSource {
    /** 源名称，仅用于日志与「行情来自 xx」提示 */
    val name: String

    /** 批量拉现价；返回 code -> Quote。无法识别的代码可缺失。 */
    suspend fun fetchQuotes(codes: List<Pair<String, Int>>): Map<String, Quote>

    /** 单只拉行情（含名称，用于「手动填代码」补全） */
    suspend fun fetchOne(code: String, market: Int): Quote?
}

/** 单条派息记录（源无关的中间结构） */
data class DivRecord(
    val code: String,
    val exDate: String,      // yyyy-MM-dd
    val perShare: Double,    // 每股派息（税前）
    val payDate: String? = null
)

/**
 * 派息数据源接口。股票与基金（ETF/LOF）分红口径不同，由实现内部处理。
 * 新增源（如自建后端、其他财经站点）= 实现本接口 + 注册。
 */
interface DividendDataSource {
    val name: String

    /** 拉某只标的的派息史，按日期倒序。查不到返回空列表（不是异常）。 */
    suspend fun fetchHistory(code: String): List<DivRecord>
}
