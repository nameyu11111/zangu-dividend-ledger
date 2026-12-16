package com.zangu.ledger.domain.model

import java.time.ZoneId
import java.util.Locale

/** 证券标识一律为六位沪深代码、五位港股代码或大写美股代码，互不混用。 */
enum class Exchange(val title: String, val currency: String, val unit: String, val zone: ZoneId) {
    CN("A 股", "CNY", "元", ZoneId.of("Asia/Shanghai")),
    HK("港股", "HKD", "港元", ZoneId.of("Asia/Hong_Kong")),
    US("美股", "USD", "美元", ZoneId.of("America/New_York"));

    val sign get() = when (this) { CN -> "¥"; HK -> "HK$"; US -> "US$" }
    val example get() = when (this) { CN -> "601318"; HK -> "00700"; US -> "AAPL" }

    fun normalize(input: String): String? {
        val s = input.trim().uppercase(Locale.US)
        return when (this) {
            CN -> s.removePrefix("SH").removePrefix("SZ").removeSuffix(".SH").removeSuffix(".SZ")
                .takeIf { it.matches(cn) && it != "000000" }
            HK -> s.removePrefix("HK").removeSuffix(".HK").takeIf {
                it.length in 1..5 && it.all { ch -> ch in '0'..'9' } && it.toInt() > 0
            }?.padStart(5, '0')
            US -> s.removePrefix("US:").removeSuffix(".US").replace('-', '.').takeIf { it.matches(us) }
        }
    }

    companion object {
        private val cn = Regex("[0-9]{6}")
        private val hk = Regex("[0-9]{5}")
        private val us = Regex("[A-Z][A-Z0-9]{0,8}(?:[.][A-Z0-9]{1,3})?")
        fun from(code: String): Exchange = when {
            hk.matches(code) -> HK
            code.firstOrNull()?.isLetter() == true -> US
            else -> CN
        }
        fun canonical(code: String): String? = CN.normalize(code) ?: HK.normalize(code) ?: US.normalize(code)
        fun valid(code: String) = from(code).normalize(code) == code
        fun market(code: String): Int = when (from(code)) {
            HK -> 116
            US -> 105
            CN -> if (code.firstOrNull() in listOf('6', '5', '9')) 1 else 0
        }
    }
}
