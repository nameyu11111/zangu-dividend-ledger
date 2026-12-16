package com.zangu.ledger.ui

import java.text.DecimalFormat
import java.util.Locale
import kotlin.math.abs

/** 统一格式化（SOP 二：禁止各处自写格式化）。金额口径与网页版一致。 */
object Fmt {
    /** 0 视为无效，便于传给需要可空时间戳的函数 */
    fun Long.ifValid(): Long? = if (this > 0) this else null

    private val money2 = DecimalFormat("#,##0.00")
    private val money0 = DecimalFormat("#,##0")
    private val price3 = DecimalFormat("#,##0.000")

    /** 大额自动转万 */
    fun yuan(v: Double): String = when {
        abs(v) >= 100_000_000 -> trim(money2.format(v / 100_000_000)) + "亿"
        abs(v) >= 10_000 -> trim(money2.format(v / 10_000)) + "万"
        else -> money0.format(v)
    }

    fun money(v: Double): String = money2.format(v)
    fun moneyInt(v: Double): String = money0.format(v)
    fun price(v: Double): String = price3.format(v)

    /** 小数比率 → 百分比字符串，如 0.0523 → 5.23% */
    fun pct(v: Double?, digits: Int = 2): String {
        if (v == null || v.isNaN()) return "—"
        return String.format(Locale.US, "%.${digits}f%%", v * 100)
    }

    /**
     * 涨跌前缀的日期表达（对齐网页版 dayLabel）：
     * 今天→「今日」、昨天→「昨天」、更早→「N 天前」。无日期→「涨跌」。
     */
    /**
     * 涨跌前缀（基于行情接口时间戳，比字符串日期更准）：
     * 同一自然日 →「今日」；昨天 →「昨天」；更早 →「N 天前」。
     */
    fun dayLabelOf(ts: Long?): String {
        if (ts == null || ts <= 0) return "涨跌"
        val cal = java.util.Calendar.getInstance()
        val nowY = cal.get(java.util.Calendar.YEAR)
        val nowD = cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = ts
        val y = cal.get(java.util.Calendar.YEAR)
        val d = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val diff = if (y == nowY) nowD - d else {
            // 跨年：用毫秒差兜底
            ((System.currentTimeMillis() - ts) / 86_400_000L).toInt()
        }
        return when {
            diff <= 0 -> "今日"
            diff == 1 -> "昨天"
            else -> "$diff 天前"
        }
    }

    /** 行情更新时间，精确到分钟：12-10 11:46 */
    fun timeMin(ts: Long?): String {
        if (ts == null || ts <= 0) return "—"
        return java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(java.util.Date(ts))
    }

    fun dayLabel(dateStr: String?): String {
        if (dateStr.isNullOrBlank()) return "涨跌"
        val d = runCatching {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val t = fmt.parse(dateStr.take(10)) ?: return@runCatching null
            ((System.currentTimeMillis() - t.time) / 86_400_000L).toInt()
        }.getOrNull() ?: return "涨跌"
        return when {
            d <= 0 -> "今日"
            d == 1 -> "昨天"
            else -> "$d 天前"
        }
    }

    fun signed(v: Double): String = (if (v >= 0) "+" else "-") + money0.format(abs(v))
    fun signedPct(v: Double?): String = if (v == null) "—" else (if (v >= 0) "+" else "") + pct(v)

    fun shares(v: Double): String =
        if (v % 1.0 == 0.0) money0.format(v) else DecimalFormat("#,##0.########").format(v)

    /** 去掉整数字符串结尾的多余 .00 / .0 */
    private fun trim(s: String): String = s.trimEnd('0').trimEnd('.')

    /**
     * 输入框回填后再解析：先去掉千分位逗号/空格（Fmt.price 会带逗号，直接 toDoubleOrNull 会返回 null）。
     * 这是实测踩过的坑：手动现价 "1,523.000" 存不进去。
     */
    fun toNum(text: String): Double? {
        val clean = text.replace(",", "").replace("，", "").replace(" ", "").trim()
        if (clean.isEmpty()) return null
        return clean.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /**
     * 日期归一化：手输/输入法可能带全角字符（实测出现「2025－01－01」），
     * 统一成全角转半角的标准 yyyy-MM-dd，否则字符串比较和日期解析都会出错。
     */
    fun date(text: String): String {
        val t = text.trim()
            .replace('－', '-').replace('—', '-').replace('/', '-').replace('.', '-')
            .replace('０', '0').replace('１', '1').replace('２', '2').replace('３', '3')
            .replace('４', '4').replace('５', '5').replace('６', '6').replace('７', '7')
            .replace('８', '8').replace('９', '9')
        // 只保留 yyyy-MM-dd 前 10 位
        return t.take(10)
    }

    /** 回填输入框用：不带千分位，保证能被 toNum 直接解析 */
    fun inputNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.8f", v).trimEnd('0').trimEnd('.')

    /** 阈值这类整数优先显示（5 而不是 5.0） */
    fun threshold(v: Double): String =
        if (v.isFinite()) java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString() else "—"
}
