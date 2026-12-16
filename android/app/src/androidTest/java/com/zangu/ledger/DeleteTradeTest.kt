package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.exchange.BackupReader
import com.zangu.ledger.data.exchange.ExchangeFormat
import com.zangu.ledger.data.exchange.JsonExchangeImpl
import com.zangu.ledger.data.local.*
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.TradeInput
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class DeleteTradeTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(), AppDatabase::class.java
    ).build()
    private val exchange = JsonExchangeImpl(db, "test")
    private val format = ExchangeFormat.JSON_V1
    private val repo = LedgerRepo(db, DataSourceRegistry())
    private val buy = TradeInput("601234", "示例股份", 1, false, 53.6, 200.0, "2026-12-02", 5.0, "10:02")
    @After fun close() = db.close()

    private suspend fun record(t: TradeInput = buy): TradeEntity {
        repo.recordTrade(t, true, true)
        return db.tradeDao().byCode(t.code).maxBy { it.id }
    }

    @Test fun deleteFirstAndReplaySalesThenRestoreFromBackup() = runBlocking {
        val first = record()
        val second = record(buy.copy(date = "2026-12-03", price = 60.0))
        val sale = record(buy.copy(date = "2026-12-05", price = 66.0, qty = 100.0, sell = true))
        val plan = repo.previewDeleteTrade(first)
        assertEquals(2, plan.laterCount)
        assertEquals(100.0, plan.shares, 0.0)
        assertEquals(60.025, plan.cost!!, 1e-8)
        repo.deleteTrade(plan)
        assertEquals(listOf(sale.id, second.id), db.tradeDao().all().map { it.id })
        assertTrue(db.tradeDao().all().all { it.costPrice == 60.025 })
        assertEquals("2026-12-03", repo.loadItems().single().startDate)
        assertEquals("2026-12-03", db.lotDao().all().single().date)
        val data = exchange.export(format)
        exchange.import(data, format)
        val newSale = db.tradeDao().all().first()
        repo.deleteTrade(repo.previewDeleteTrade(newSale))
        assertEquals(200.0, repo.loadItems().single().shares, 0.0)
        repo.deleteTrade(repo.previewDeleteTrade(db.tradeDao().all().single()))
        assertTrue(db.tradeDao().all().isEmpty())
        assertTrue(repo.loadItems().isEmpty())
        assertTrue(db.lotDao().all().isEmpty())
    }

    @Test fun restoresWatchAndPreservesOtherStocksAndDividends() = runBlocking {
        repo.saveWatch(WatchEntity("w1", buy.code, 1, buy.name, 5.0, "观察", null))
        val first = record()
        record(buy.copy(code = "AAPL", market = 105, name = "苹果", qty = 1.25))
        val dividend = DividendEntity("d", buy.code, buy.name, buy.date, buy.date, 1.0, 10.0, 0.0, 10.0, "manual")
        repo.saveDividends(listOf(dividend))
        val plan = repo.previewDeleteTrade(first)
        assertTrue(plan.restoresWatch)
        repo.deleteTrade(plan)
        assertEquals("观察", db.watchDao().all().single().note)
        assertEquals("AAPL", db.tradeDao().all().single().code)
        assertEquals(1.25, repo.loadItems().single().shares, 0.0)
        assertEquals(dividend, db.dividendDao().all().single())
        assertTrue(runCatching { repo.deleteTrade(plan) }.isFailure)
    }

    @Test fun legacyOpeningWithBuyingCostsAndSaleCanBeRecovered() = runBlocking {
        val base = ItemEntity("manual", buy.code, 1, buy.name, 400.0, 48.0, null, 1000.0,
            100.0, "留存", "2025-12-16", 3, 5.0)
        repo.saveItem(base, listOf(LotEntity(base.id, base.startDate, base.shares)))
        val purchase = record()
        record(buy.copy(date = "2026-12-04", sell = true, qty = 100.0))
        db.tradeDao().updateAll(db.tradeDao().all().map { it.copy(beforeState = null) })
        val plan = repo.previewDeleteTrade(purchase.copy(beforeState = null))
        assertTrue(plan.legacy)
        repo.deleteTrade(plan)
        val actual = repo.loadItems().single()
        assertEquals(300.0, actual.shares, 0.0)
        assertEquals(48.0, actual.cost, 1e-8)
        assertEquals(48.0, db.tradeDao().all().single().costPrice, 1e-8)
        assertEquals("留存", actual.note)
        repo.deleteTrade(repo.previewDeleteTrade(db.tradeDao().all().single()))
        assertEquals(400.0, repo.loadItems().single().shares, 0.0)
    }

    @Test fun oversoldAndStalePreviewsCannotChangePosition() = runBlocking {
        val first = record()
        val outdated = repo.previewDeleteTrade(first)
        val sale = record(buy.copy(date = "2026-12-04", sell = true))
        assertTrue(runCatching { repo.deleteTrade(outdated) }.isFailure)
        val invalid = repo.previewDeleteTrade(first)
        assertTrue(invalid.historyOnly)
        assertTrue(runCatching { repo.deleteTrade(invalid) }.isFailure)
        assertEquals(2, db.tradeDao().all().size)
        assertEquals(0.0, repo.loadItems().single().shares, 0.0)
        repo.deleteTrade(repo.previewDeleteTrade(sale))
        assertEquals(200.0, repo.loadItems().single().shares, 0.0)
        assertEquals(200.0, db.lotDao().all().single().qty, 0.0)
    }

    @Test fun editedCostRequiresExplicitRecordOnlyConfirmation() = runBlocking {
        val buyRow = record()
        val item = repo.loadItems().single()
        assertTrue(repo.editHolding(item, item.copy(cost = 37.0)))
        val plan = repo.previewDeleteTrade(buyRow)
        assertTrue(plan.historyOnly)
        repo.deleteTrade(plan, keepHolding = true)
        assertTrue(db.tradeDao().all().isEmpty())
        assertEquals(37.0, repo.loadItems().single().cost, 0.0)
    }

    @Test fun saleReversalReinstatesActualBatchesWithFractionalShares() = runBlocking {
        val apple = buy.copy(code = "AAPL", market = 105, name = "苹果", qty = 0.1, fee = 0.0)
        record(apple)
        record(apple.copy(qty = 0.2, date = "2026-12-03", price = 210.0))
        val original = db.lotDao().all()
        val sale = record(apple.copy(qty = 0.3, date = "2026-12-04", sell = true))
        assertEquals(0.0, repo.loadItems().single().shares, 0.0)
        repo.deleteTrade(repo.previewDeleteTrade(sale))
        assertEquals(original, db.lotDao().all())
    }
}
