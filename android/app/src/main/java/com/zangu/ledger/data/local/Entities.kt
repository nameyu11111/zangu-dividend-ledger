package com.zangu.ledger.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room 实体：字段与网页版 zangu_v1 严格对应，便于双向导入导出。
 * 纪律（SOP 三·3）：改表必须加 Migration，禁止 destructive fallback（会清用户数据）。
 */

/** 持仓标的 */
@Entity(tableName = "item")
data class ItemEntity(
    @PrimaryKey val id: String,
    val code: String,
    val market: Int,
    val name: String,
    val shares: Double,
    val cost: Double,
    val manualPrice: Double?,
    val targetShares: Double,
    val addShares: Double,
    val note: String,
    val startDate: String,
    val planEvery: Int,
    val addYield: Double,
    /** 阈值区排序位置；-1 表示未排过 */
    val sortIndex: Int = -1
)

/** 持仓批次（红利税按批次持有天数分档） */
@Entity(tableName = "lot", primaryKeys = ["itemId", "date", "qty"])
data class LotEntity(
    val itemId: String,
    val date: String,
    val qty: Double
)

/** 观望标的（只盯阈值，不进持仓统计） */
@Entity(tableName = "watch")
data class WatchEntity(
    @PrimaryKey val id: String,
    val code: String,
    val market: Int,
    val name: String,
    val addYield: Double,
    val note: String,
    val manualPrice: Double?,
    val sortIndex: Int = -1
)

/** 分红记录（用户自己的入账） */
@Entity(tableName = "dividend")
data class DividendEntity(
    @PrimaryKey val id: String,
    val code: String,
    val name: String,
    val exDate: String,
    val payDate: String,
    val perShare: Double,
    val shares: Double,
    val taxRate: Double,
    val net: Double,
    val source: String
)

/**
 * 标的派息史（来自数据源，用于算股息率）。
 * 与「用户入账的 dividend」分开存，避免混淆（网页版 S.divHist 同理）。
 */
@Entity(tableName = "div_hist", primaryKeys = ["code", "exDate"])
data class DivHistEntity(
    val code: String,
    val exDate: String,
    val perShare: Double
)

/** 行情缓存（离线时用最后已知价） */
@Entity(tableName = "quote")
data class QuoteEntity(
    @PrimaryKey val code: String,
    val price: Double,
    val prevClose: Double?,
    val chgPct: Double?,
    val name: String?,
    val date: String?,
    val updatedAt: Long,
    /** 行情接口给的时间戳（东财 f124 ×1000），用于「今日/昨天/N 天前」和分钟级更新时间 */
    val tradeTime: Long = 0L
)

/** 全局配置：单行表，id 恒为 1 */
@Entity(tableName = "cfg")
data class CfgEntity(
    @PrimaryKey val id: Int = 1,
    val annualExpense: Double = 0.0,
    val monthGoal: Double = 0.0,
    val yearGoal: Double = 0.0,
    val taxDefault: Double = 0.0,
    /** 逗号分隔的代码顺序，对应网页版 cfg.yieldOrder */
    val yieldOrder: String = "",
    /** 行情最后更新时间，用于判断是否过期 */
    val quoteTime: Long = 0L,
    /** 是否已提示过通知权限（避免反复弹） */
    val notifyAsked: Boolean = false,
    val hkGoal: Double? = null,
    val hkExpense: Double? = null,
    val hkTax: Double? = null,
    val usGoal: Double? = null,
    val usExpense: Double? = null,
    val usTax: Double? = null
)

/**
 * 成交记录（买入/卖出）。
 *
 * 手续费口径（A 股惯例）：
 * - 买入手续费计入成本（costPrice 为重算后的加权成本，便于核对）
 * - 卖出手续费从回款扣除；costPrice 是卖出当时的成本价快照，用来算已实现盈亏
 */
@Entity(tableName = "trade")
data class TradeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val name: String,
    /** buy / sell */
    val side: String,
    val date: String,          // yyyy-MM-dd 成交日
    val price: Double,         // 成交价
    val qty: Double,           // 成交股数
    val fee: Double,           // 手续费合计（佣金+过户费+印花税）
    /** 买入：成交金额+手续费；卖出：成交金额-手续费 */
    val netAmount: Double,
    /** 卖出时的成本价快照，用于算已实现盈亏；买入记重算后的成本 */
    val costPrice: Double,
    val createdAt: Long,
    /** 截图中的实际成交时分或时分秒，旧记录和手记留空，不能拿录入时间替代。 */
    val executionTime: String? = null,
    /** 成交前的实际持仓与批次，用于更正错账；升级前的流水为 null。 */
    val beforeState: String? = null
)

/**
 * 操作日志（对应网页版 S.logs）：加仓/减仓/添加等，持仓页显示最近 6 条。
 * 会定期清理（超过 90 天自动删），不无限堆积。
 */
@Entity(tableName = "op_log")
data class OpLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,        // yyyy-MM-dd
    val text: String,
    val createdAt: Long
)

/**
 * 方案2 预留：通知去重日志。
 * 现在就建表，方案2 启用时直接用，避免再改表结构。
 */
@Entity(tableName = "notify_log", primaryKeys = ["code", "date"])
data class NotifyLogEntity(
    val code: String,
    val date: String,        // yyyy-MM-dd
    val yieldAt: Double,
    val notifiedAt: Long
)
