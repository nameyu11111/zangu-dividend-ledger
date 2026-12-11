package com.zangu.ledger

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.local.ItemEntity
import com.zangu.ledger.data.local.WatchEntity
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * S6 验收：阈值区拖动排序落库正确。
 * 校验两点：
 * 1. reorder 后 sortIndex 与 yieldOrder 一致；
 * 2. 未排过的（sortIndex = -1）排在已排项之后，不会抢到最前。
 */
@RunWith(AndroidJUnit4::class)
class ReorderTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LedgerRepo

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repo = LedgerRepo(db, DataSourceRegistry())
    }

    @After
    fun tearDown() = db.close()

    private fun item(id: String, code: String) = ItemEntity(
        id = id, code = code, market = 1, name = code, shares = 100.0, cost = 1.0,
        manualPrice = null, targetShares = 0.0, addShares = 0.0, note = "",
        startDate = "2025-01-01", planEvery = 1, addYield = 3.0
    )

    @Test
    fun 拖到最前_顺序落库且持久() {
        runBlocking {
            db.itemDao().upsertAll(listOf(item("1", "600900"), item("2", "601398"), item("3", "510880")))
            // 把最后一只拖到第一位
            repo.reorder(listOf("510880", "600900", "601398"))

            val codes = repo.loadItems().map { it.code }
            assertEquals(listOf("510880", "600900", "601398"), codes)
            // yieldOrder 同步
            assertEquals("510880,600900,601398", repo.cfg().yieldOrder)
        }
    }

    @Test
    fun 未排过的排在已排之后() {
        runBlocking {
            db.itemDao().upsertAll(listOf(item("1", "600900"), item("2", "601398")))
            repo.reorder(listOf("601398"))          // 只排一只
            // 新加一只（sortIndex 默认 -1）
            db.itemDao().upsert(item("3", "510880"))

            val codes = repo.loadItems().map { it.code }
            // 已排的在前；同为未排序（-1）时按 code 升序 → 510880 在 600900 之前
            assertEquals("已排的在前，未排在最后", listOf("601398", "510880", "600900"), codes)
        }
    }

    @Test
    fun 持仓与观望混合排序() {
        runBlocking {
            db.itemDao().upsert(item("1", "600900"))
            db.watchDao().upsert(
                WatchEntity("w1", "601006", 1, "大秦铁路", 3.2, "", null)
            )
            repo.reorder(listOf("601006", "600900"))
            assertEquals("601006,600900", repo.cfg().yieldOrder)
            assertEquals(0, db.watchDao().all().first().sortIndex)
            assertEquals(1, db.itemDao().all().first().sortIndex)
        }
    }
}
