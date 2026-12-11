package com.zangu.ledger.data.remote

/**
 * 数据源注册表：按优先级排列，逐个尝试，全失败才向用户报错。
 *
 * 为什么要有这一层：网页版为了绕跨域写过「东财多镜像 + 腾讯脚本注入」的兜底，
 * 那种逻辑散落在各处、加一个新源要改很多地方。App 里统一收敛到 Registry。
 *
 * 扩展方式（不改上层）：
 *   registry.addMarket(MyNewSource())        // 排在末尾作为兜底
 *   registry.prependMarket(MyFastSource())   // 排到最前优先使用
 */
class DataSourceRegistry {
    private val markets = mutableListOf<MarketDataSource>()
    private val dividends = mutableListOf<DividendDataSource>()

    fun addMarket(src: MarketDataSource) { markets.add(src) }
    fun prependMarket(src: MarketDataSource) { markets.add(0, src) }
    fun addDividend(src: DividendDataSource) { dividends.add(src) }
    fun prependDividend(src: DividendDataSource) { dividends.add(0, src) }

    /**
     * 逐个源尝试，返回第一个成功且非空的结果。
     *
     * 注意：必须显式切到 IO —— suspend 函数自己不会切线程，
     * 在 viewModelScope（主线程调度器）里调用会直接抛 NetworkOnMainThreadException（实测踩过）。
     */
    suspend fun quotes(codes: List<Pair<String, Int>>): Map<String, com.zangu.ledger.domain.model.Quote> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        for (s in markets) {
            // 不要静默吞异常：调试期必须能看到每个源为什么失败
            val r = runCatching { s.fetchQuotes(codes) }
                .onFailure { android.util.Log.w("Zangu", "行情源[${s.name}] 异常: ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
            android.util.Log.d("Zangu", "行情源[${s.name}] 返回 ${r?.size ?: 0} 条")
            if (!r.isNullOrEmpty()) return@withContext r
        }
        emptyMap()
    }

    suspend fun quoteOne(code: String, market: Int): com.zangu.ledger.domain.model.Quote? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            for (s in markets) {
                val r = runCatching { s.fetchOne(code, market) }
                    .onFailure { android.util.Log.w("Zangu", "单只行情[${s.name}] 失败: ${it.javaClass.simpleName}") }
                    .getOrNull()
                if (r != null) return@withContext r
            }
            null
        }

    suspend fun divHistory(code: String): List<DivRecord> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            for (s in dividends) {
                val r = runCatching { s.fetchHistory(code) }
                    .onFailure { android.util.Log.w("Zangu", "派息史[${s.name}] 失败: ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull()
                if (!r.isNullOrEmpty()) return@withContext r
            }
            emptyList()
        }
}
