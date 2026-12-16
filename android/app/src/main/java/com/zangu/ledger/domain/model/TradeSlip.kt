package com.zangu.ledger.domain.model

import java.text.Normalizer
import java.time.LocalDate
import kotlin.math.abs

/** 一条交割流水。净额保留截图中的绝对值，用于独立核对。 */
data class TradeSlip(
    val sell: Boolean,
    val name: String,
    val code: String?,
    val price: String,
    val quantity: String,
    val fee: String,
    val net: Double,
    val date: LocalDate,
    val inferredYear: Boolean,
    val time: String,
    val sourceImage: Int = 1
) {
    fun matchesAmount(amount: Double): Boolean = abs(net - amount) < 0.005001
}

data class SlipBatch(val slips: List<TradeSlip>, val unread: List<String>, val imageCount: Int = 1)

object TradeSlipParser {
    private val heading = Regex("""(?:证券|股票)(买入|卖出)""")
    private val top = Regex("""^[-:]*([一-鿿A-Za-z0-9* &.-]+?)(?:\s*\(?(\d{5,6}|(?<=\()[A-Za-z][A-Za-z0-9.-]{0,11})\)?)?\s+(\d+(?:\.\d{1,4})?)\s+([+-]?\d+(?:\.\d{1,2})?)$""")
    private val bottom = Regex("""^([买卖]?)(?:(20\d{2})[-./年])?(\d{1,2})[-./月](\d{1,2})日?\s*(\d{1,2}:[0-5]\d(?::[0-5]\d)?)\s+(\d+(?:\.\d{1,8})?)\s+(\d+(?:\.\d{1,2})?)$""")

    private fun normalize(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
        .replace(Regex("[−﹣—–一](?=\\d)"), "-")
        .replace(Regex("[−﹣—–]"), "-")
        .replace(Regex("""(?<=\d)\s*,\s*(?=\d{3}(?:\D|$))"""), "")
        .replace(Regex("\\s+"), " ").trim()
        .replace(Regex("""\s*([.:])\s*""")) { it.value.trim() }
        .replace(Regex("""([+-])\s+(?=\d)""")) { it.value.trim() }
        .replace(Regex("""(?<=[一-鿿]) (?=[一-鿿])"""), "")

    /** 每个成交标题只使用紧邻的下一行。缺行时保留提示，不能把后面一笔的数字拼进来。 */
    fun parseBatch(lines: List<String>, today: LocalDate = LocalDate.now()): SlipBatch {
        val rows = lines.map(::normalize).filter { it.isNotBlank() }
        val slips = mutableListOf<TradeSlip>()
        val unread = mutableListOf<String>()
        for ((i, row) in rows.withIndex()) {
            val hit = heading.find(row)
            if (hit == null) {
                if (bottom.matches(row.replace("买 ", "买").replace("卖 ", "卖")) &&
                    (i == 0 || !heading.containsMatchIn(rows[i - 1]))) {
                    unread += "有一行缺少证券名称或买卖方向"
                }
                continue
            }
            try {
                require(hit.next() == null) { "多笔成交挤在同一行，请换清晰截图" }
                slips += parsePair(row, rows.getOrNull(i + 1).orEmpty(), hit, today)
            } catch (e: IllegalArgumentException) {
                val label = row.substring(hit.range.first).substringBefore(" ").take(16)
                unread += "$label · ${e.message}"
            }
        }
        require(slips.isNotEmpty()) {
            unread.firstOrNull() ?: "请选包含「证券买入」或「证券卖出」的成交截图"
        }
        return SlipBatch(slips, unread)
    }

    fun parse(lines: List<String>, today: LocalDate = LocalDate.now()): TradeSlip {
        val batch = parseBatch(lines, today)
        require(batch.slips.size == 1 && batch.unread.isEmpty()) { "需要一条完整成交记录" }
        return batch.slips.single()
    }

    private fun parsePair(row: String, detail: String, hit: MatchResult, today: LocalDate): TradeSlip {
        val sell = hit.groupValues[1] == "卖出"
        val first = row.substring(hit.range.last + 1).trim()
            .replace(Regex("""(?<=\d)-(?=\d)"""), " -")
            .replace(Regex("""(?<=\d)\+(?=\d)"""), " +")
            .replace(Regex("""\s+\("""), "(")
            .replace(Regex("""^[-:]\s+"""), "")
            // 仅修正末尾金额中被 OCR 错读为点的千分位。单价与股数仍独立核对。
            .replace(Regex("""(?<=\d)\.(?=(?:\d{3}\.)+\d{2}$)"""), "")
        val a = requireNotNull(top.matchEntire(first)) { "未读清名称、成交价或收付金额，请保留完整的成交行" }.groupValues
        val b = requireNotNull(bottom.matchEntire(detail.replace("买 ", "买").replace("卖 ", "卖"))) {
            "未读清日期、股数或手续费，请保留成交记录的第二行"
        }.groupValues
        require((b[1].isEmpty() || b[1] == if (sell) "卖" else "买") &&
            !a[4].startsWith(if (sell) "-" else "+")) {
            "买卖标记和收付方向不一致，请检查原图"
        }
        require(b[5].substringBefore(":").toInt() <= 23) { "成交时间无效，请检查原图" }
        val month = b[3].toInt()
        val day = b[4].toInt()
        val year = b[2].toIntOrNull()
        val date = requireNotNull(if (year != null) {
            runCatching { LocalDate.of(year, month, day) }.getOrNull()
        } else {
            // 无年份时找最近一次有效日期，涵盖跨年和 2 月 29 日。
            (today.year downTo today.year - 7).firstNotNullOfOrNull { y ->
                runCatching { LocalDate.of(y, month, day) }.getOrNull()?.takeIf { !it.isAfter(today) }
            }
        }) { "成交日期无效，请换一张清晰的截图" }
        require(a[1].length in 2..20 && a[3].toDouble() > 0 && b[6].toDoubleOrNull()?.let { it > 0 } == true) {
            "未读清股票名称、价格或股数，请换图重试"
        }
        return TradeSlip(sell, a[1].trim(), a[2].ifEmpty { null }, a[3], b[6].replace(Regex("[.]0+$"), ""), b[7],
            abs(a[4].toDouble()), date, b[2].isEmpty(), b[5])
    }
}
