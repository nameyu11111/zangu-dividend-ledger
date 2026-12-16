package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.remote.MarketDataSource
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.Exchange
import com.zangu.ledger.domain.model.Quote
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class QuoteUpdateTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    private val sources = DataSourceRegistry()
    private val repo = LedgerRepo(db, sources)
    private val now = Instant.parse("2026-12-16T02:05:00Z")
    private fun quote(code: String, age: Long, price: Double) = Quote(code, price, 10.0, 0.0, null,
        "2026-12-16", now.minusSeconds(age).toEpochMilli())
    private fun market(fetch: (List<String>) -> Map<String, Quote>) {
        sources.addMarket(object : MarketDataSource {
            override val name = "离线桩"
            override suspend fun fetchQuotes(codes: List<Pair<String, Int>>) = fetch(codes.map { it.first })
            override suspend fun fetchOne(code: String, market: Int) = null
        })
    }
    @After fun close() = db.close()

    @Test fun delayedQuotesTryFallbackAndNeverRewindCache() = runBlocking {
        val ticker = "601318"
        val other = "600900"
        for (code in listOf(ticker, other, "00700", "AAPL"))
            repo.saveWatch(WatchEntity(code,code,Exchange.market(code),code,0.0,"",null))
        var age = 300L
        var fallback = true
        val queries = mutableListOf<List<String>>()
        market { codes -> queries += codes; codes.associateWith { quote(it, if (it == ticker) age else 1L, 10.0) } }
        market { codes -> queries += codes; if (fallback) codes.associateWith { quote(it, 2L, 11.0) } else emptyMap() }
        val result = repo.refreshQuotes { now }
        assertEquals(setOf(ticker, other), result.advanced)
        assertEquals(listOf(ticker), queries.last())
        assertEquals(11.0, repo.loadQuotes().getValue(ticker).price, 0.0)
        fallback = false
        age = 8L
        val again = repo.refreshQuotes { now }
        assertEquals(setOf(ticker), again.missing)
        assertTrue(again.advanced.isEmpty())
        assertEquals(11.0, repo.loadQuotes().getValue(ticker).price, 0.0)
        assertEquals(setOf("00700"), repo.refreshQuotes(Exchange.HK) { now }.targets)
        assertEquals(setOf("AAPL"), repo.refreshQuotes(Exchange.US) { now }.targets)
    }
}
