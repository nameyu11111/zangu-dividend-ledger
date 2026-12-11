package com.zangu.ledger.data.local

import android.content.SharedPreferences

/**
 * 被用户删掉的分红「墓碑」：key = `code|日期`。
 *
 * 为什么要它：App 每次启动、以及点「从东方财富拉取」时，都会把持仓后的派息自动入账
 * （用户 2026-12-10 定的默认行为）。以前没有墓碑，用户删掉一条自动入账的记录后，
 * 下次启动又被按估值补回来 —— 实测删掉后重启，5 笔变回 6 笔（v2.3.7 修复）。
 *
 * 存在 SharedPreferences 而不是建表：不改数据库结构，不需要 Migration。
 */
class DividendTombstones(private val sp: SharedPreferences) {

    fun contains(key: String): Boolean = sp.getBoolean(key, false)

    fun add(keys: Collection<String>) {
        val editor = sp.edit()
        keys.forEach { editor.putBoolean(it, true) }
        editor.apply()
    }

    fun clear() {
        sp.edit().clear().apply()
    }

    companion object {
        private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        const val FILE = "zangu_dividend_tombstones"

        fun key(code: String, date: String): String = "$code|$date"

        /**
         * 删一条分红时要挡住的全部 key：除权日、到账日，以及自动入账 id 里带的原始日期
         * （自动入账的 id 形如 d_<code>_<原除权日>，用户可能把日期改过）。
         */
        fun keysOf(id: String, code: String, exDate: String, payDate: String): List<String> {
            val keys = linkedSetOf(key(code, exDate), key(code, payDate))
            // 手动记的 id 后面还带时间戳（d_<code>_<日期>_<时间戳>），只认恰好是日期的那种
            val prefix = "d_" + code + "_"
            val fromId = id.removePrefix(prefix)
            if (id.startsWith(prefix) && DATE.matches(fromId)) keys.add(key(code, fromId))
            return keys.filter { !it.endsWith("|") }
        }
    }
}
