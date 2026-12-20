package com.zangu.ledger

import com.zangu.ledger.data.exchange.BackupReader
import com.zangu.ledger.data.local.TradeEntity
import com.zangu.ledger.domain.model.*
import com.zangu.ledger.ui.screen.tradeHistory
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TradeVerificationTest {
    private val today = LocalDate.of(2026, 12, 14)
    private val slip = TradeSlip(false, "示例股份", "601234", "53.600", "200", "5.00",
        10725.0, LocalDate.of(2026, 12, 2), true, "10:02")
    private val key = TradeKey("601234", "2026-12-02", "buy", 53.6, 200.0)
    private val trade = TradeEntity(1, "601234", "示例股份", "buy", "2026-12-02",
        53.6, 200.0, 5.0, 10725.0, 53.625, 1L, "10:02")

    private fun check(times: List<String>, recorded: Set<TradeKey> = emptySet()) =
        TradeReview(emptyList(), emptyList(), recorded).check(
            times.map { slip.copy(time = it) }, emptyMap(), today)

    @Test fun knownTimesCanSeparateSamePriceAndQuantity() {
        val checked = check(listOf("10:02", "10:04", "09:45", "10:02"))
        assertEquals(listOf(2, 0, 3, 1), checked.map { it.index })
        assertEquals(listOf(true, true, false, true), checked.map { it.selected })
        assertEquals(400.0, checked.last().before, 0.0)
    }

    @Test fun oldUntimedEntryRemainsConservative() {
        assertTrue(check(listOf("10:02", "15:00"), setOf(key)).all { it.duplicate && !it.selected })
    }

    @Test fun timestampPrecisionAndEditing() {
        val checked = check(listOf("10:02:02", "10:02:03"), setOf(key.copy(time = "10:02:02")))
        assertEquals(listOf(false, true), checked.map { it.selected })
        assertFalse(check(listOf("10:02"), setOf(key.copy(time = "10:02:59"))).single().selected)
        assertFalse(check(listOf("10:02:00"), setOf(key.copy(time = "10:02"))).single().selected)
        assertTrue(check(listOf("12", "", "25:00", "10:99", "12:30:90")).all { it.problem != null })
        assertEquals("09:05", check(listOf("9:05")).single().trade.executionTime)
        val typed = check(listOf("100205", "0940", "10:02:05"))
        assertEquals(listOf("09:40", "10:02:05", "10:02:05"), typed.map { it.trade.executionTime })
        assertEquals(listOf(true, true, false), typed.map { it.selected })
    }

    @Test fun leapDayAndGrouping() {
        val r = TradeSlipParser.parse(listOf("证券买入-示例股份 53.600 -10, 725.00", "02-29 10:02 200 5.00"), today)
        assertEquals(LocalDate.of(2024,2,29), r.date)
        assertEquals(10725.0, r.net, 0.0)
    }

    @Test fun filterAndSummarizeUsesActualNetAmounts() {
        val sell = trade.copy(id = 2, side = "sell", date = "2026-12-03", price = 56.0,
            qty = 100.0, fee = 7.8, netAmount = 5592.2)
        val other = trade.copy(id = 3, code = "600900", name = "长江电力")
        val list = listOf(sell, trade, other)
        val s = tradeHistory(list, "  示例  2026/12 ", "")
        assertEquals(listOf(sell, trade), s.entries)
        assertEquals(10725.0, s.spent, 0.0001)
        assertEquals(5592.2, s.received, 0.0001)
        assertEquals(12.8, s.fees, 0.0001)
        assertEquals(listOf(trade), tradeHistory(list, "601234", "buy").entries)
        assertEquals(listOf(sell), tradeHistory(list, "", "sell").entries)
        assertTrue(tradeHistory(list, "不存在", "").entries.isEmpty())
    }

    private fun read(s: String) = BackupReader.parse(s.toByteArray())
    private val backup = """{"v":1,"schemaVersion":2,"cfg":{},"watch":[],"divs":[],"items":[],
        "trades":[{"id":1,"code":"601234","name":"示例股份","side":"buy","date":"2026-12-02",
        "price":53.6,"qty":200,"fee":5,"netAmount":10725,"costPrice":53.625,"createdAt":1,"executionTime":"10:02"}]}"""

    @Test fun onlyRepairTrailingGroupedMoney() {
        val r = TradeSlipParser.parse(listOf("证券买入示例股份 53.600 -10.725.00", "12-02 10:02 200 5.00"), today)
        assertEquals("53.600", r.price)
        assertEquals(10725.0, r.net, 0.0)
        val checked = TradeReview(emptyList(), emptyList(), emptySet()).check(
            listOf(r.copy(code = "601234", quantity = "201")), emptyMap(), today)
        assertFalse(checked.single().selected)
    }

    @Test fun backupIncludesTimeAndFee() {
        assertEquals(trade, read(backup).trades!!.single())
        assertNull(read("""{"v":1,"items":[]}""").trades)
        assertTrue(read(backup.substringBefore("\"trades\"") + "\"trades\":[]}").trades!!.isEmpty())
    }

    @Test fun refusesMissingCorruptOrUnknownRecords() {
        listOf("{}", """{"v":1}""", """{"schemaVersion":2,"items":[]}""",
            backup.replace("10725", "100"), backup.replace("10:02", "29:30"), backup.replace("2026-12-02", "2026-02-30"),
            backup.replace("\"schemaVersion\":2", "\"schemaVersion\":${com.zangu.ledger.data.exchange.ExportMeta.CURRENT_SCHEMA + 1}"),
            backup.replace("\"qty\":200", "\"qty\":-200")).forEach {
            assertTrue(it, runCatching { read(it) }.isFailure)
        }
    }
}
