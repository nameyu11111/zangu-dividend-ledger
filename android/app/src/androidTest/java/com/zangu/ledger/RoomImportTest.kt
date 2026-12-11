package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zangu.ledger.data.exchange.ExchangeFormat
import com.zangu.ledger.data.exchange.JsonExchangeImpl
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.CfgEntity
import com.zangu.ledger.data.local.DivHistEntity
import com.zangu.ledger.data.local.DividendEntity
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.LotEntity
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S2 验收：真实 Room 落库 + 网页版备份导入 + 导出后条数一致。
 * 在模拟器/真机上跑（connectedDebugAndroidTest）。
 */
@RunWith(AndroidJUnit4::class)
class RoomImportTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LedgerRepo
    private lateinit var exchange: JsonExchangeImpl

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = LedgerRepo(db, DataSourceRegistry())
        exchange = JsonExchangeImpl(db, "2.0.0-test")
    }

    @After
    fun tearDown() = db.close()

    private val legacyJson = """
    {"v":1,"cfg":{"monthGoal":2000,"yieldOrder":["600900","601398"]},
     "items":[
      {"id":"a","code":"601398","market":1,"name":"工商银行","shares":20000,"cost":5.6,
       "target":50000,"add":500,"note":"","startDate":"2024-03-15","planEvery":1,"addYield":5,
       "lots":[{"d":"2024-03-15","q":20000}]},
      {"id":"b","code":"600900","market":1,"name":"长江电力","shares":1500,"cost":27.2,
       "target":4000,"add":100,"note":"","startDate":"2025-01-08","planEvery":4,"addYield":3.2}],
     "watch":[{"id":"w1","code":"601006","market":1,"name":"大秦铁路","addYield":3.2,"note":""}],
     "divs":[{"id":"d1","code":"601398","name":"工商银行","exDate":"2026-07-10","payDate":"2026-07-10",
       "perShare":0.306,"shares":20000,"tax":10,"net":5508}],
     "divHist":{"601398":[{"exDate":"2026-07-10","perShare":0.306}]}}
    """.trimIndent()

    @Test
    fun 导入网页版备份_条数一致且能读回() {
        val r = exchange.import(legacyJson.toByteArray(), ExchangeFormat.JSON_V1)
        assertEquals("持仓 2 只", 2, r.items)
        assertEquals("分红 1 笔", 1, r.dividends)
        assertEquals("观望 1 只", 1, r.watch)

        runBlocking {
            assertEquals(2, repo.loadItems().size)
            assertEquals(1, repo.loadDividends().size)
            assertEquals(1, repo.loadWatch().size)
            // 批次：601398 显式 1 批 + 600900 兜底 1 批
            val items = repo.loadItems()
            assertEquals(1, items.first { it.code == "601398" }.lots.size)
            assertEquals(1, items.first { it.code == "600900" }.lots.size)
            // 配置
            assertEquals(2000.0, repo.cfg().monthGoal, 0.001)
        }
    }

    @Test
    fun 导出后结构与网页版兼容且可再导入() {
        exchange.import(legacyJson.toByteArray(), ExchangeFormat.JSON_V1)
        val dumped = exchange.export(ExchangeFormat.JSON_V1).toString(Charsets.UTF_8)
        assertTrue("应带 schemaVersion", dumped.contains("schemaVersion"))
        assertTrue("应带 items", dumped.contains("\"items\""))
        assertTrue("应带 watch", dumped.contains("\"watch\""))
        assertTrue("应带 divHist", dumped.contains("\"divHist\""))

        // 往返：清库后再导入导出内容，条数应一致
        val r2 = exchange.import(dumped.toByteArray(), ExchangeFormat.JSON_V1)
        assertEquals(2, r2.items)
        assertEquals(1, r2.dividends)
        assertEquals(1, r2.watch)
    }

    @Test
    fun 空库时汇总为零且不崩() {
        runBlocking {
            val t = repo.totals()
            assertEquals(0.0, t.marketValue, 0.001)
            assertEquals(0.0, t.annualIncomeNet, 0.001)
            assertTrue(repo.hits().isEmpty())
        }
    }

    @Test
    fun 阈值命中能读出观望股() {
        exchange.import(legacyJson.toByteArray(), ExchangeFormat.JSON_V1)
        runBlocking {
            // 手工塞一条行情与派息史，验证 hits 计算链路
            db.quoteDao().upsertAll(listOf(
                com.zangu.ledger.data.local.QuoteEntity("601398", 9.05, 9.0, 0.5, "工商银行", "2026-12-09", 0)
            ))
            db.divHistDao().upsertAll(listOf(
                DivHistEntity("601398", "2026-07-10", 0.306),
                DivHistEntity("601006", "2026-03-01", 0.22)
            ))
            db.quoteDao().upsertAll(listOf(
                com.zangu.ledger.data.local.QuoteEntity("601006", 4.77, 4.7, 1.0, "大秦铁路", "2026-12-09", 0)
            ))
            val hits = repo.hits()
            assertTrue("应有命中", hits.isNotEmpty())
            assertTrue("观望股应参与阈值判断", hits.any { it.isWatch && it.code == "601006" })
        }
    }
}
