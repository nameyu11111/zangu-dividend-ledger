package com.zangu.ledger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.zangu.ledger.data.ocr.ScreenshotReader
import com.zangu.ledger.domain.model.TradeReview
import com.zangu.ledger.domain.model.TradeSlipParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Locale

/** 全部绘制为虚拟成交，原图不会进测试包。 */
class LongScreenshotTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun fixture(filename: String, minutes: List<Int>, height: Int = 184): Uri {
        val bmp = Bitmap.createBitmap(1142, minutes.size * height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 45f }
            canvas.drawColor(Color.WHITE)
            for ((i, minute) in minutes.withIndex()) {
                val y = i * height + 70f
                paint.color = Color.BLACK
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText("证券买入-示例股份", 8f, y, paint)
                paint.color = Color.GRAY
                canvas.drawText("12-08 " + String.format(Locale.US, "10:%02d", minute), 55f, y + 75f, paint)
                paint.color = Color.BLACK
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText("53.600", 717f, y, paint)
                canvas.drawText("200", 717f, y + 75f, paint)
                canvas.drawText("5.00", 1098f, y + 75f, paint)
                paint.color = Color.rgb(72, 131, 204)
                canvas.drawText("-10,725.00", 1098f, y, paint)
                paint.color = Color.LTGRAY
                canvas.drawLine(4f, y + 109f, 1138f, y + 109f, paint)
            }
            val file = File(context.cacheDir, filename)
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Uri.fromFile(file)
        } finally { bmp.recycle() }
    }

    @Test fun longScreenshotPreservesEveryTime() {
        val minutes = (1..36).toList()
        val uri = fixture("long.png", minutes)
        val segments = mutableSetOf<Int>()
        val rows = runBlocking { ScreenshotReader.read(context, uri) { i, _ -> segments += i } }
        assertTrue(segments.size > 1)
        val batch = TradeSlipParser.parseBatch(rows)
        assertEquals(rows.toString(), 36, batch.slips.size)
        assertTrue(batch.unread.toString(), batch.unread.isEmpty())
        assertEquals(minutes, batch.slips.map { it.time.substringAfter(':').toInt() })
        assertTrue(batch.slips.all { it.name == "示例股份" && it.matchesAmount(10725.0) })
    }

    @Test fun tenPicturesShareReaderAndKeepSourceOrder() {
        val images = (1..10).map { fixture("shot-$it.png", listOf(it)) }
        val progress = linkedSetOf<Int>()
        val batch = runBlocking {
            ScreenshotReader.readBatch(context, images) { index, _, _, _ -> progress.add(index) }
        }
        assertTrue(batch.unread.toString(), batch.unread.isEmpty())
        assertEquals(10, batch.imageCount)
        assertEquals((1..10).toList(), progress.toList())
        assertEquals((1..10).toList(), batch.slips.map { it.sourceImage })
        assertEquals((1..10).toList(), batch.slips.map { it.time.takeLast(2).toInt() })
    }

    @Test fun brokenImageDoesNotDiscardGoodOnes() {
        val one = fixture("readable.png", listOf(1))
        val missing = Uri.fromFile(File(context.cacheDir, "not-an-image.png"))
        val three = fixture("also-readable.png", listOf(2))
        val batch = runBlocking { ScreenshotReader.readBatch(context, listOf(one, missing, three)) }
        assertEquals(listOf(1, 3), batch.slips.map { it.sourceImage })
        assertTrue(batch.unread.single().startsWith("第 2 张"))
    }

    @Test fun repeatedRowsInTwoPicturesAreNotCountedTwice() {
        val one = fixture("first.png", listOf(15, 14, 13))
        val two = fixture("second.png", listOf(13, 12, 11))
        val batch = runBlocking { ScreenshotReader.readBatch(context, listOf(one, two)) }
        assertTrue(batch.unread.toString(), batch.unread.isEmpty())
        assertEquals(listOf(1, 1, 1, 2, 2, 2), batch.slips.map { it.sourceImage })
        val slips = batch.slips.map { it.copy(code = "601234") }
        val review = TradeReview(emptyList(), emptyList(), emptySet()).check(slips, emptyMap())
        assertEquals(6, review.size)
        assertEquals(5, review.count { it.selected })
        assertEquals(1, review.count { it.duplicate })
        assertEquals(800.0, review.last().before, 0.001)
    }
}
