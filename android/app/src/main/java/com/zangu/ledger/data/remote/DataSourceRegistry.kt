package com.zangu.ledger.data.remote

import com.zangu.ledger.domain.model.Quote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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

    /** 单个源只返回部分代码时，后备源只请求缺失或不合格的部分。 */
    suspend fun quotes(
        codes: List<Pair<String, Int>>,
        accept: (Quote) -> Boolean = { it.price.isFinite() && it.price > 0.0 }
    ): Map<String, Quote> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val result = linkedMapOf<String, Quote>()
        var missing = codes.distinctBy { it.first }
        for (s in markets) {
            if (missing.isEmpty()) break
            currentCoroutineContext().ensureActive()
            val data = try {
                s.fetchQuotes(missing)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Zangu", "行情源[${s.name}] 异常: ${e.javaClass.simpleName}")
                continue
            }
            for ((code, _) in missing) {
                val quote = data[code] ?: continue
                if (quote.code == code && accept(quote)) result[code] = quote
            }
            missing = missing.filterNot { it.first in result }
        }
        result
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
