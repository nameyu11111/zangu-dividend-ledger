package com.zangu.ledger

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.local.*
import com.zangu.ledger.data.notify.PeriodicCheck
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.remote.MarketDataSource
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.Quote
import com.zangu.ledger.domain.model.TradeInput
import com.zangu.ledger.domain.notify.*
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

/** 独立内存库、独立偏好与固定时间，不调整设备时间，也不实际向系统发出测试行情。 */
class PeriodicCheckTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val prefsName = "check_test_" + System.nanoTime()
    private val context = object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences(prefsName, mode)
    }
    private val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
    private val sources = DataSourceRegistry()
    private val repo = LedgerRepo(db, sources)
    private var now = Instant.parse("2026-12-16T02:00:00Z")
    private val day = "2026-12-16"
    private val code = "601318"
    private val watch = WatchEntity("w", "600900", 1, "乙", 4.0, "观望备注", 22.5, 7)
    private val holding = ItemEntity("a", code, 1, "甲", 200.0, 50.0, 49.0, 500.0, 100.0,
        "持仓备注", "2023-01-01", 1, 4.0, 5)
    private val lots = listOf(LotEntity("a", "2023-01-01", 200.0))
    private val posted = mutableListOf<Pair<AlertGroup, Boolean>>()
    private val sender = object : Notifier {
        var allowed = true
        override fun canNotify() = allowed
        override fun post(group: AlertGroup, hideDetails: Boolean): Boolean {
            posted += group to hideDetails
            return true
        }
        override fun test() = false
        override fun cancelAlerts() = Unit
    }
    private fun scheduler() = PeriodicCheck(context, repo, sources, db.notifyLogDao(), sender) { now }
    private fun market(query: suspend (List<String>) -> Map<String, Quote>) {
        sources.addMarket(object : MarketDataSource {
            override val name = "测试行情"
            override suspend fun fetchQuotes(codes: List<Pair<String, Int>>) = query(codes.map { it.first })
            override suspend fun fetchOne(code: String, market: Int): Quote? = null
        })
    }
    private fun quote(ticker: String) = Quote(ticker, 55.0, 55.0, 0.0, null, day, now.toEpochMilli())
    private suspend fun seed() {
        repo.saveItem(holding, lots)
        repo.saveWatch(watch)
        repo.saveWatch(watch.copy(id = "off", code = "600000", addYield = 0.0))
        db.divHistDao().upsertAll(listOf(DivHistEntity(code, "2025-12-20", 2.5),
            DivHistEntity(watch.code, "2025-12-20", 2.5)))
    }

    @After fun close() {
        db.close()
        app.deleteSharedPreferences(prefsName)
    }

    @Test fun checksEligibleCodesOnlyAndNeverWritesTradesOrQuotes() = runBlocking {
        seed()
        val queries = mutableListOf<List<String>>()
        market { keys ->
            queries += keys
            mapOf(code to quote(code), watch.code to quote(watch.code).copy(tradeTime = 0L))
        }
        market { keys -> queries += keys; mapOf(watch.code to quote(watch.code)) }
        val first = scheduler()
        first.checkBackground()
        assertEquals(listOf(listOf(code, watch.code), listOf(watch.code)), queries)
        assertEquals(2, posted.size)
        assertTrue(posted.all { it.second })
        assertEquals(2, posted.first().first.events.size)
        assertTrue(posted.last().first.forecast)
        assertEquals(now.toEpochMilli(), first.status.value.backgroundAt)
        assertEquals(3, db.notifyLogDao().since(day).size)
        scheduler().checkBackground()
        first.runCheckNow()
        assertEquals(2, posted.size)
        assertEquals(2, queries.size)
        assertTrue(repo.loadQuotes().isEmpty())
        assertTrue(repo.loadDividends().isEmpty())
        assertTrue(db.tradeDao().all().isEmpty())
        assertEquals(holding, db.itemDao().all().single())
        assertEquals(lots, db.lotDao().all())
    }

    @Test fun quietOrPermissionDeniedQueriesNothingAndOfflineStillForecasts() = runBlocking {
        seed()
        var calls = 0
        market { calls++; throw java.io.IOException("offline") }
        val check = scheduler()
        val start = now
        now = Instant.parse("2026-12-16T12:00:00Z")
        check.checkBackground()
        assertTrue(check.status.value.message.contains("静默"))
        now = start
        sender.allowed = false
        check.checkBackground()
        assertEquals(0, calls)
        assertTrue(posted.isEmpty())
        sender.allowed = true
        check.checkBackground()
        assertEquals(1, calls)
        assertTrue(posted.single().first.forecast)
        assertTrue(check.status.value.message.contains("跳过"))
    }

    @Test fun changingLedgerWhileWaitingInvalidatesResultsWithoutBlockingRestore() = runBlocking {
        seed()
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        market { keys -> entered.complete(Unit); resume.await(); keys.associateWith { quote(it) } }
        val check = scheduler()
        val run = async { check.checkBackground() }
        withTimeout(6000) {
            entered.await()
            check.changingLedger { db.watchDao().clear() }
        }
        resume.complete(Unit)
        run.await()
        assertTrue(posted.isEmpty())
        assertTrue(db.notifyLogDao().since(day).isEmpty())
    }

    @Test fun disableOrRaiseThresholdWhileFetchingSuppressesOldHits() = runBlocking {
        seed()
        market { keys ->
            repo.setThreshold(holding.id, code, false, 0.0)
            repo.setThreshold(watch.id, watch.code, true, 8.0)
            keys.associateWith { quote(it) }
        }
        scheduler().checkBackground()
        assertTrue(posted.single().first.forecast)
        assertTrue(db.notifyLogDao().byDate(day).isEmpty())
    }

    @Test fun thresholdUpdateDoesNotClobberNotesPriceOrOrderAndRejectsStaleEdits() = runBlocking {
        seed()
        val old = repo.loadItems().single()
        assertTrue(repo.setThreshold(watch.id, watch.code, true, 5.25))
        assertTrue(repo.setThreshold(holding.id, code, false, 4.65))
        assertFalse(repo.setThreshold("deleted", code, false, 7.0))
        assertEquals(watch.copy(addYield = 5.25), db.watchDao().all().first { it.id == watch.id })
        assertEquals(holding.copy(addYield = 4.65), db.itemDao().all().single())
        assertFalse(repo.editHolding(old, old.copy(note = "过期")))
        val current = repo.loadItems().single()
        val updated = current.copy(manualPrice = 51.2, planEvery = 3, addShares = 25.0)
        assertTrue(repo.editHolding(current, updated))
        assertEquals(holding.copy(addYield = 4.65, manualPrice = 51.2, planEvery = 3, addShares = 25.0),
            db.itemDao().all().single())
        assertEquals(lots, db.lotDao().all())
    }

    @Test fun watchingToHoldingKeepsSettingsThenFullSaleDisablesAlerts() = runBlocking {
        repo.saveWatch(watch)
        val buy = TradeInput(watch.code, watch.name, watch.market, false, 23.5, 100.0, "2026-12-10", 5.0)
        repo.recordTrade(buy, allowNew = true, allowDuplicate = false)
        assertTrue(repo.loadWatch().isEmpty())
        val item = db.itemDao().all().single()
        assertEquals(watch.addYield, item.addYield, 0.0)
        assertEquals(watch.note, item.note)
        assertEquals(watch.manualPrice, item.manualPrice)
        assertEquals(watch.sortIndex, item.sortIndex)
        repo.recordTrade(buy.copy(sell = true, date = "2026-12-11"), allowNew = false, allowDuplicate = false)
        db.divHistDao().upsertAll(listOf(DivHistEntity(watch.code, "2025-12-20", 2.5)))
        var requests = 0
        market { requests++; mapOf(watch.code to quote(watch.code)) }
        scheduler().checkBackground()
        assertFalse(repo.loadItems().single().isHolding)
        assertEquals(0, requests)
        assertTrue(posted.isEmpty())
        assertEquals(2, db.tradeDao().all().size)
    }

    @Test fun concurrentAutoRecordingSkipsFutureEventsAndRespectsManualEntry() = runBlocking {
        repo.saveItem(holding, lots)
        db.divHistDao().upsertAll(listOf(DivHistEntity(code, "2024-07-09", 1.0),
            DivHistEntity(code, "2025-07-09", 1.0), DivHistEntity(code, "2099-12-30", 2.0)))
        val manual = DividendEntity("manual", code, holding.name, "2025-07-09", "2025-07-11",
            1.25, holding.shares, 0.0, 250.0, "manual")
        repo.saveDividends(listOf(manual))
        val recorded = List(4) { async(Dispatchers.Default) { repo.autoRecordDividends() } }.awaitAll()
        assertEquals(1, recorded.sum())
        val saved = db.dividendDao().all()
        assertEquals(2, saved.size)
        assertTrue(manual in saved)
        assertFalse(saved.any { it.exDate.startsWith("2099") })
    }

    @Test fun openingQuantityAndLotsStayTogether() = runBlocking {
        seed()
        val before = repo.loadItems().single()
        assertTrue(repo.editHolding(before, before.copy(shares = 300.0, startDate = "2024-01-01")))
        assertEquals(listOf(LotEntity("a", "2024-01-01", 300.0)), db.lotDao().all())
        repo.saveItem(holding, listOf(LotEntity("a", "2023-01-01", 100.0), LotEntity("a", "2023-02-01", 100.0)))
        val twoLots = repo.loadItems().single()
        assertFalse(repo.editHolding(twoLots, twoLots.copy(shares = 350.0)))
        assertEquals(2, db.lotDao().all().size)
        assertEquals(200.0, repo.loadItems().single().shares, 0.0)
    }
}
