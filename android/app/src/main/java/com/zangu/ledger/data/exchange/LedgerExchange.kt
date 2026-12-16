package com.zangu.ledger.data.exchange

/**
 * 账本导入导出接口 —— 供「备份/恢复」与「其他软件读写」共用。
 *
 * 版本纪律（务必遵守，见 SOP 三·五·4）：
 * - 导出必须带 schemaVersion；
 * - 导入按版本分派，新版本只新增解析分支，绝不改老分支 —— 老备份永远可读。
 */
interface LedgerExchange {
    /** 导出为字节内容（JSON / CSV 等由实现决定，format 说明用途） */
    fun export(format: ExchangeFormat): ByteArray

    /** 从字节内容导入；失败抛异常并带可读原因 */
    fun import(bytes: ByteArray, format: ExchangeFormat): ImportResult
}

enum class ExchangeFormat(val mime: String, val ext: String) {
    /** 与网页版 zangu_v1 结构兼容，双向可读 —— 这是主通道 */
    JSON_V1("application/json", "json"),
    /** 分红明细 CSV，给人看 / 给 Excel */
    CSV_DIVIDENDS("text/csv", "csv")
}

data class ImportResult(
    val items: Int,
    val dividends: Int,
    val watch: Int,
    val warnings: List<String> = emptyList(),
    /** 旧备份没有成交记录，与明确备份了 0 笔区分。 */
    val trades: Int? = null
)

/** 导出文件头信息，所有格式都要能追溯到版本（排查问题靠它） */
data class ExportMeta(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAt: String
) {
    companion object {
        /** 对外数据结构版本。任何字段增删都要 +1。 */
        const val CURRENT_SCHEMA = 3
    }
}
