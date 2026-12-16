package com.zangu.ledger.data.exchange

import com.zangu.ledger.data.local.AppDatabase
import kotlinx.coroutines.runBlocking

/**
 * 分红明细 CSV（给人看 / 给 Excel）。
 * 只做导出：导入走 JSON（CSV 结构不适合承载完整账本）。
 */
class CsvExchangeImpl(private val db: AppDatabase) : LedgerExchange {

    override fun export(format: ExchangeFormat): ByteArray {
        require(format == ExchangeFormat.CSV_DIVIDENDS) { "CSV 实现只支持 CSV_DIVIDENDS" }
        val rows = runBlocking { db.dividendDao().all() }
        val sb = StringBuilder()
        // BOM：Excel 打开中文不乱码
        sb.append('\uFEFF')
        sb.append("代码,名称,币种,到账日期,除权日,每股派息,持有股数,税率%,税后金额\n")
        rows.forEach { d ->
            sb.append(
                listOf(
                    d.code, d.name, com.zangu.ledger.domain.model.Exchange.from(d.code).currency, d.payDate, d.exDate,
                    d.perShare, d.shares, d.taxRate, d.net
                ).joinToString(",") { escape(it.toString()) }
            ).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    override fun import(bytes: ByteArray, format: ExchangeFormat): ImportResult =
        throw UnsupportedOperationException("CSV 仅支持导出，导入请用 JSON 备份")

    private fun escape(v: String): String =
        if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v
}
