package com.zangu.ledger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.local.AppDatabase
import com.zangu.ledger.data.ocr.ScreenshotReader
import com.zangu.ledger.data.remote.DataSourceRegistry
import com.zangu.ledger.data.repo.LedgerRepo
import com.zangu.ledger.domain.model.TradeInput
import com.zangu.ledger.domain.model.TradeReview
import com.zangu.ledger.domain.model.TradeSlipParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TradeScreenshotTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun mixedScreenshot() {
        val bmp = Bitmap.createBitmap(1142, 940, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 45f }
        canvas.drawColor(Color.WHITE)
        fun draw(i: Int, title: String, price: String, net: String, date: String, qty: String, fee: String) {
            val y = i * 184f + 74f
            pen.color = Color.BLACK
            pen.textAlign = Paint.Align.LEFT
            canvas.drawText(title, 8f, y, pen)
            pen.color = Color.GRAY
            canvas.drawText(date, 55f, y + 75f, pen)
            pen.textAlign = Paint.Align.RIGHT
            pen.color = Color.BLACK
            canvas.drawText(price, 717f, y, pen)
            canvas.drawText(qty, 717f, y + 75f, pen)
            canvas.drawText(fee, 1098f, y + 75f, pen)
            pen.color = Color.rgb(54, 120, 198)
            canvas.drawText(net, 1098f, y, pen)
            pen.color = Color.LTGRAY
            canvas.drawLine(0f, y + 110f, 1142f, y + 110f, pen)
        }
        draw(0, "证券卖出-示例股份", "56.000", "5,592.20", "12-05 14:23", "100", "7.80")
        draw(1, "证券买入-长江电力", "23.500", "-2,355.00", "12-05 10:21", "100", "5.00")
        draw(2, "证券卖出-长江电力", "24.000", "2,393.80", "12-04 14:03", "100", "6.20")
        draw(3, "证券买入-长江电力", "23.000", "-4,605.00", "12-03 09:58", "200", "5.00")
        draw(4, "证券买入-示例股份", "53.600", "-10,725.00", "12-02 10:02", "200", "5.00")
        val pic = File(ctx.cacheDir, "synthetic-batch.png")
        pic.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val rows = runBlocking { ScreenshotReader.read(ctx, Uri.fromFile(pic)) }
        val batch = TradeSlipParser.parseBatch(rows)
        assertEquals(rows.toString(), 5, batch.slips.size)
        assertTrue(batch.unread.isEmpty())
        assertEquals(2, batch.slips.count { it.sell })
        assertTrue(batch.slips.all { it.matchesAmount(it.price.toDouble() * it.quantity.toDouble() +
            (if (it.sell) -1 else 1) * it.fee.toDouble()) })
    }

    @Test fun batchRollbackAndReplay() {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        try {
            runBlocking {
                val repo = LedgerRepo(db, DataSourceRegistry())
                val batch = TradeSlipParser.parseBatch(listOf(
                    "证券卖出-示例股份 56.000 5,592.20", "12-05 10:30 100 7.80",
                    "证券买入-示例股份 53.600 -10,725.00", "12-02 10:02 200 5.00"
                )).slips.map { it.copy(code = "601234") }
                val rows = TradeReview(emptyList(), emptyList(), emptySet()).check(batch, emptyMap())
                val bad = rows.last().copy(trade = rows.last().trade.copy(qty = 201.0))
                assertTrue(runCatching { repo.recordBatch(listOf(rows.first(), bad), false) }.isFailure)
                assertTrue(db.tradeDao().all().isEmpty())
                assertTrue(repo.loadItems().isEmpty())
                assertTrue(db.lotDao().all().isEmpty())
                repo.recordBatch(rows, false)
                assertEquals(100.0, repo.loadItems().single().shares, 0.0)
                assertEquals(53.625, repo.loadItems().single().cost, 0.0001)
                assertTrue(runCatching { repo.recordBatch(rows, false) }.isFailure)
                assertEquals(2, db.tradeDao().all().size)
                assertEquals(100.0, db.lotDao().all().single().qty, 0.0)
            }
        } finally {
            db.close()
        }
    }

    @Test fun recognizeSale() {
        // 由测试绘制一笔独立的卖出记录，不在工程中保留真实交割单。
        val bmp = Bitmap.createBitmap(1142, 340, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 46f }
        canvas.drawColor(Color.WHITE)
        canvas.drawText("证券卖出-示例股份", 8f, 76f, pen)
        canvas.drawText("56.000", 565f, 76f, pen)
        canvas.drawText("5,592.20", 906f, 76f, pen)
        canvas.drawText("12-03 10:23", 55f, 154f, pen)
        canvas.drawText("100", 634f, 154f, pen)
        canvas.drawText("7.80", 993f, 154f, pen)
        canvas.drawText("明细          买入          卖出          条件单          看行情", 16f, 277f, pen)
        val pic = File(ctx.cacheDir, "synthetic-sale.png")
        pic.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val rows = runBlocking { ScreenshotReader.read(ctx, Uri.fromFile(pic)) }
        val sale = TradeSlipParser.parse(rows)
        assertTrue(sale.sell)
        assertEquals("示例股份", sale.name)
        assertEquals("100", sale.quantity)
        assertEquals(7.8, sale.fee.toDouble(), 0.001)
        assertTrue(sale.matchesAmount(5592.20))
    }

    @Test fun tradeLedgerRoundTrip() {
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        try {
            runBlocking {
                val repo = LedgerRepo(db, DataSourceRegistry())
                val buy = TradeInput("601234", "示例股份", 1, false, 53.6, 200.0, "2026-12-02", 5.0)
                val sell = buy.copy(sell = true, qty = 100.0, price = 56.0, fee = 7.8, date = "2026-12-03")
                assertTrue(runCatching { repo.recordTrade(sell, true, false) }.isFailure)
                repo.recordTrade(buy, true, false)
                assertEquals(53.625, repo.loadItems().single().cost, 0.00001)
                assertTrue(runCatching { repo.recordTrade(buy, false, false) }.isFailure)
                assertTrue(runCatching { repo.recordTrade(sell.copy(qty = 201.0), false, false) }.isFailure)
                assertEquals(1, db.tradeDao().all().size)
                repo.recordTrade(buy, false, true)
                assertEquals(400.0, repo.loadItems().single().lots.single().qty, 0.0)
                assertEquals(229.70, repo.recordTrade(sell, false, false), 0.00001)
                assertEquals(300.0, repo.loadItems().single().shares, 0.0)
                assertEquals(300.0, repo.loadItems().single().lots.single().qty, 0.0)
                assertEquals(5592.20, db.tradeDao().all().first().netAmount, 0.0001)
                assertEquals(3, db.tradeDao().all().size)
            }
        } finally {
            db.close()
        }
    }
}
