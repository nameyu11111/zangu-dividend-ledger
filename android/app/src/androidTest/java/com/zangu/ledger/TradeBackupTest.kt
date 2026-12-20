package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.exchange.BackupReader
import com.zangu.ledger.data.exchange.ExchangeFormat
import com.zangu.ledger.data.exchange.JsonExchangeImpl
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.TradeInput
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TradeBackupTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(), AppDatabase::class.java
    ).build()
    private val exchange = JsonExchangeImpl(db, "test")
    private val format = ExchangeFormat.JSON_V1
    private val repo = LedgerRepo(db, DataSourceRegistry())
    private val buy = TradeInput("601234", "示例股份", 1, false, 53.6, 200.0, "2026-12-02", 5.0, "10:02")
    @After fun close() = db.close()

    @Test fun nativeCurrencyBooksAndSettingsSurviveRestore() = runBlocking {
        val hk = buy.copy(code = "00700", name = "腾讯控股", market = 116, qty = 100.0, price = 500.0, fee = 25.0)
        val us = buy.copy(code = "AAPL", name = "苹果", market = 105, qty = 0.25, price = 200.0, fee = 0.25)
        listOf(buy, hk, us).forEach { repo.recordTrade(it, true, false) }
        repo.saveCfg(repo.cfg().copy(monthGoal = 500.0, hkGoal = 1000.0, usGoal = 15.0, usTax = 15.0))
        val bytes = exchange.export(format)
        repo.saveCfg(com.zangu.ledger.data.local.CfgEntity())
        exchange.import(bytes, format)
        val cnBook = repo.snapshot()
        val hkBook = repo.snapshot(com.zangu.ledger.domain.model.Exchange.HK)
        val usBook = repo.snapshot(com.zangu.ledger.domain.model.Exchange.US)
        assertEquals(10725.0, cnBook.totals.costValue, 1e-6)
        assertEquals(50025.0, hkBook.totals.costValue, 1e-6)
        assertEquals(50.25, usBook.totals.costValue, 1e-6)
        assertEquals(1000.0, requireNotNull(hkBook.cfg.hkGoal), 0.0)
        assertEquals("AAPL", usBook.trades.single().code)
        assertEquals(0.85, com.zangu.ledger.domain.calc.Calc.afterTaxFactor(usBook.items.single()), 1e-6)
        assertEquals(1.0, com.zangu.ledger.domain.calc.Calc.afterTaxFactor(hkBook.items.single()), 1e-6)
        assertEquals(listOf(3,0,0,3), cnBook.globalCounts)
    }

    @Test fun sameDayTwoPurchasesAndSaleRoundTrip() = runBlocking {
        repo.recordTrade(buy, true, false)
        repo.recordTrade(buy.copy(executionTime = "10:05"), false, false)
        assertTrue(runCatching { repo.recordTrade(buy.copy(executionTime = "10:05:11"), false, false) }.isFailure)
        repo.recordTrade(buy.copy(sell = true, qty = 100.0, price = 56.0, date = "2026-12-03",
            executionTime = "14:20:05", fee = 7.80), false, false)
        val before = db.tradeDao().all()
        assertEquals(listOf("14:20:05", "10:05", "10:02"), before.map { it.executionTime })
        val bytes = exchange.export(format)
        db.tradeDao().clear()
        db.itemDao().clear()
        db.lotDao().clear()
        val result = exchange.import(bytes, format)
        assertEquals(3, result.trades)
        assertEquals(before, db.tradeDao().all())
        assertEquals(300.0, repo.loadItems().single().shares, 0.00001)
        assertEquals(300.0, repo.loadItems().single().lots.single().qty, 0.00001)
        assertEquals(53.625, repo.loadItems().single().cost, 0.00001)
        assertEquals(17.8, before.sumOf { it.fee }, 0.00001)
        exchange.import(bytes, format)
        assertEquals(3, db.tradeDao().all().size)
    }

    @Test fun legacyKeepsAndExplicitEmptyReplacesHistory() = runBlocking {
        val empty = exchange.export(format)
        repo.recordTrade(buy.copy(executionTime = null), true, false)
        val result = exchange.import("""{"items":[],"v":1}""".toByteArray(), format)
        assertNull(result.trades)
        assertNull(db.tradeDao().all().single().executionTime)
        exchange.import(empty, format)
        assertTrue(db.tradeDao().all().isEmpty())
    }

    @Test fun rejectBadBackupWithoutClearing() = runBlocking {
        repo.recordTrade(buy, true, false)
        val bytes = exchange.export(format)
        assertTrue(runCatching { exchange.import("{}".toByteArray(), format) }.isFailure)
        assertTrue(runCatching {
            exchange.import(bytes.toString(Charsets.UTF_8).replace("10:02", "bad").toByteArray(), format)
        }.isFailure)
        assertEquals(200.0, repo.loadItems().single().shares, 0.0)
        assertEquals(1, db.tradeDao().all().size)
    }

    @Test fun corruptHoldingsDoNotReplaceCurrentData() = runBlocking {
        repo.recordTrade(buy, true, false)
        val json = exchange.export(format).toString(Charsets.UTF_8)
        val changes: List<(JSONObject) -> Unit> = listOf(
            { it.remove("cost") }, { it.remove("shares") }, { it.remove("lots") },
            { it.put("cost", "oops") },
            { it.getJSONArray("lots").getJSONObject(0).remove("q") },
            { it.getJSONArray("lots").getJSONObject(0).put("d", "2026-02-29") },
            { val lots = it.getJSONArray("lots"); lots.put(lots.getJSONObject(0)) }
        )
        repo.recordTrade(buy.copy(executionTime = "10:06"), false, false)
        changes.forEach { change ->
            val bad = JSONObject(json)
            change(bad.getJSONArray("items").getJSONObject(0))
            assertTrue(runCatching { exchange.import(bad.toString().toByteArray(), format) }.isFailure)
            assertEquals(400.0, repo.loadItems().single().shares, 0.0)
            assertEquals(2, db.tradeDao().all().size)
        }
    }

    @Test fun restoresMarketTimeAndPreservesLocalSettingsAndLogs() = runBlocking {
        val quote = com.zangu.ledger.data.local.QuoteEntity("601234", 53.6, 55.0, 1.0, "示例股份",
            "2026-12-02", 2200L, 2100L)
        db.quoteDao().upsertAll(listOf(quote))
        val bytes = exchange.export(format)
        val backup = BackupReader.parse(bytes)
        assertNotNull(backup.exportedAt)
        db.quoteDao().clear()
        db.cfgDao().put(com.zangu.ledger.data.local.CfgEntity(notifyAsked = true))
        db.opLogDao().insert(com.zangu.ledger.data.local.OpLogEntity(date = "2026-12-08", text = "记录", createdAt = 2L))
        exchange.restore(backup)
        assertEquals(quote, db.quoteDao().all().single())
        assertTrue(db.cfgDao().get()!!.notifyAsked)
        assertEquals("记录", db.opLogDao().recent(1).single().text)
    }

    @Test fun transactionRollsBackAllTablesIfInsertFails() = runBlocking {
        repo.recordTrade(buy, true, false)
        val preview = BackupReader.parse(exchange.export(format))
        val trades = requireNotNull(preview.trades)
        val invalid = preview.copy(trades = trades + trades)
        repo.recordTrade(buy.copy(executionTime = "10:06"), false, false)
        assertTrue(runCatching { exchange.restore(invalid) }.isFailure)
        assertEquals(2, db.tradeDao().all().size)
        assertEquals(400.0, repo.loadItems().single().shares, 0.0)
        assertEquals(400.0, db.lotDao().all().single().qty, 0.0)
    }
}
