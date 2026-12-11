package com.zangu.ledger

import com.zangu.ledger.data.exchange.LegacyImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S2 验收：网页版备份能被无损解析。
 * 用一段与网页版真实结构一致的样例（含 lots / watch / divHist / 老数据缺 lots 的情况）。
 */
class LegacyImporterTest {

    private val sample = """
    {
      "v": 1,
      "cfg": {"annualExpense":120000,"monthGoal":2000,"yearGoal":0,"taxDefault":10,
              "quoteTime":1700000000000,"yieldOrder":["600900","601398"]},
      "items": [
        {"id":"a","code":"601398","market":1,"name":"工商银行","shares":20000,"cost":5.6,"price":null,
         "target":50000,"add":500,"note":"","startDate":"2024-03-15","planEvery":1,"addYield":5,
         "lots":[{"d":"2024-03-15","q":20000}]},
        {"id":"b","code":"600900","market":1,"name":"长江电力","shares":1500,"cost":27.2,
         "target":4000,"add":100,"note":"底仓","startDate":"2025-01-08","planEvery":4,"addYield":3.2},
        {"id":"c","code":"510880","market":1,"name":"红利ETF华泰柏瑞","shares":10000,"cost":3.05,
         "target":30000,"add":1000,"note":"","startDate":"2025-06-11","planEvery":1,"addYield":4,
         "lots":[{"d":"2025-06-11","q":10000}]}
      ],
      "watch": [
        {"id":"w1","code":"601006","market":1,"name":"大秦铁路","addYield":3.2,"note":"","price":4.77},
        {"id":"w2","code":"601398","market":1,"name":"重复的","addYield":1,"note":""}
      ],
      "divs": [
        {"id":"d1","code":"601398","name":"工商银行","exDate":"2026-07-10","payDate":"2026-07-10",
         "perShare":0.306,"shares":20000,"tax":10,"net":5508},
        {"id":"d2","code":"600900","name":"长江电力","exDate":"2026-05-20","payDate":"2026-05-20",
         "perShare":0.87,"shares":1500,"tax":10,"net":1174.5}
      ],
      "divHist": {"601398":[{"exDate":"2026-07-10","perShare":0.306}]}
    }
    """.trimIndent()

    @Test
    fun `解析持仓与批次`() {
        val p = LegacyImporter.parse(sample)
        assertEquals("持仓应为 3 只", 3, p.items.size)

        val icbc = p.items.first { it.code == "601398" }
        assertEquals(20000.0, icbc.shares, 0.001)
        assertEquals(5.0, icbc.addYield, 0.001)
        assertEquals("未填 price 应为 null", null, icbc.manualPrice)

        val cjdl = p.items.first { it.code == "600900" }
        assertEquals(4, cjdl.planEvery)          // 每 4 个月
        assertNull("老数据没有 price 字段", cjdl.manualPrice)

        // 601398 有 lots；600900 没有 lots，应兜底为「整体一批」
        assertEquals("批次总数应为 3（2 显式 + 1 兜底）", 3, p.lots.size)
        val cjdlLots = p.lots.filter { it.itemId == "b" }
        assertEquals(1, cjdlLots.size)
        assertEquals(1500.0, cjdlLots[0].qty, 0.001)
        assertEquals("2025-01-08", cjdlLots[0].date)
    }

    @Test
    fun `观望去重且跳过与持仓重复的代码`() {
        val p = LegacyImporter.parse(sample)
        assertEquals("观望应只剩 1 只（601398 与持仓重复被跳过）", 1, p.watch.size)
        assertEquals("601006", p.watch[0].code)
        assertEquals(4.77, p.watch[0].manualPrice!!, 0.001)
        assertTrue("应给出重复告警", p.warnings.any { it.contains("既在持仓又在观望") })
    }

    @Test
    fun `分红与派息史`() {
        val p = LegacyImporter.parse(sample)
        assertEquals(2, p.dividends.size)
        assertEquals(5508.0, p.dividends.first { it.id == "d1" }.net, 0.001)
        assertEquals(10.0, p.dividends.first { it.id == "d1" }.taxRate, 0.001)

        assertEquals(1, p.divHist.size)
        assertEquals("601398", p.divHist[0].code)
        assertEquals(0.306, p.divHist[0].perShare, 0.0001)
    }

    @Test
    fun `配置与排序`() {
        val p = LegacyImporter.parse(sample)
        assertEquals(2000.0, p.cfg.monthGoal, 0.001)
        assertEquals("600900,601398", p.cfg.yieldOrder)
        // 601398 在排序里是第 2 位 → sortIndex 应为 1；510880 未排过 → -1
        assertEquals(1, p.items.first { it.code == "601398" }.sortIndex)
        assertEquals(-1, p.items.first { it.code == "510880" }.sortIndex)
    }

    @Test
    fun `空备份不崩`() {
        val p = LegacyImporter.parse("""{"v":1}""")
        assertEquals(0, p.items.size)
        assertEquals(0, p.dividends.size)
        assertTrue("应提示缺 items", p.warnings.any { it.contains("没有 items") })
    }
}
