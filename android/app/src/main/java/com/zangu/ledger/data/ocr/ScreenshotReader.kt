package com.zangu.ledger.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.zangu.ledger.domain.model.SlipBatch
import com.zangu.ledger.domain.model.TradeSlip
import com.zangu.ledger.domain.model.TradeSlipParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object ScreenshotReader {
    private const val MAX_WIDTH = 1800
    private const val TILE = 2048
    private const val OVERLAP = 224
    private data class Row(val y: Int, val height: Int, val margin: Int, val text: String)

    private fun newClient() = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    suspend fun read(context: Context, uri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): List<String> =
        withContext(Dispatchers.IO) { newClient().use { readRows(it, context, uri, onProgress) } }

    /** 一批共用识别器，逐张解码、解析。缺行不可与下一张图的开头拼接。 */
    suspend fun readBatch(
        context: Context, uris: List<Uri>, onProgress: (Int, Int, Int, Int) -> Unit = { _, _, _, _ -> }
    ): SlipBatch = withContext(Dispatchers.IO) {
        val images = uris.distinct()
        val slips = mutableListOf<TradeSlip>()
        val warnings = mutableListOf<String>()
        newClient().use { client ->
            for ((i, uri) in images.withIndex()) {
                ensureActive()
                val label = if (images.size > 1) "第 ${i + 1} 张 · " else ""
                onProgress(i + 1, images.size, 0, 0)
                try {
                    val rows = readRows(client, context, uri) { tile, total ->
                        onProgress(i + 1, images.size, tile, total)
                    }
                    ensureActive()
                    val batch = TradeSlipParser.parseBatch(rows)
                    slips += batch.slips.map { it.copy(sourceImage = i + 1) }
                    warnings += batch.unread.map { label + it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IllegalArgumentException) {
                    warnings += label + (e.message ?: "未读清成交信息")
                } catch (_: Exception) {
                    warnings += label + "无法读取图片，请选清晰的本机截图"
                }
            }
        }
        SlipBatch(slips, warnings, images.size)
    }

    /** 普通图一次读取，长图按宽度采样并分块解码。始终仅保留一块位图。 */
    @Suppress("DEPRECATION")
    private suspend fun readRows(
        client: TextRecognizer, context: Context, uri: Uri, onProgress: (Int, Int) -> Unit
    ): List<String> {
        currentCoroutineContext().ensureActive()
        val resolver = context.contentResolver
        fun open() = requireNotNull(resolver.openInputStream(uri)) { "无法打开所选图片" }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, options) }
        val width = options.outWidth
        val height = options.outHeight
        require(width > 0 && height > 0) { "无法解码图片，请换用 PNG 或 JPG 截图" }
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (width / options.inSampleSize > MAX_WIDTH) options.inSampleSize *= 2
        val scale = options.inSampleSize
        val core = TILE * scale
        val padding = OVERLAP * scale
        val rows = mutableListOf<Row>()
        if (height / scale <= 3000) {
            onProgress(1, 1)
            val bitmap = requireNotNull(open().use { BitmapFactory.decodeStream(it, null, options) })
            rows.addAll(scanTile(client, bitmap, 0, scale))
        } else {
            open().use { input ->
                val decoder = requireNotNull(BitmapRegionDecoder.newInstance(input, false))
                try {
                    val count = (height - 1) / core + 1
                    for (i in 0 until count) {
                        currentCoroutineContext().ensureActive()
                        onProgress(i + 1, count)
                        val start = i * core
                        val end = minOf(height, start + core)
                        val rect = Rect(0, maxOf(0, start - padding), width, minOf(height, end + padding))
                        val tile = requireNotNull(decoder.decodeRegion(rect, options))
                        // 切口附近允许两个识别结果，按全图纵坐标合并，优先保留离裁切边缘更远的行。
                        // 不能按文本去重：连续多笔成交本身可能同名、同价、同量。
                        rows.addAll(scanTile(client, tile, rect.top, scale).filter {
                            it.y in (start - padding / 3)..(end + padding / 3)
                        })
                    }
                } finally {
                    decoder.recycle()
                }
            }
        }
        val merged = mutableListOf<Row>()
        for (row in rows.sortedBy { it.y }) {
            val previous = merged.lastOrNull()
            if (previous == null || row.y - previous.y > minOf(row.height, previous.height) / 2) {
                merged += row
            } else if (row.margin > previous.margin) {
                merged[merged.lastIndex] = row
            }
        }
        return merged.map { it.text }
    }

    private fun scanTile(client: TextRecognizer, bitmap: Bitmap, offset: Int, scale: Int): List<Row> {
        try {
            val result = Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
            val lines = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { it to line.text }
            }.sortedBy { it.first.centerY() }
            return buildList {
                var i = 0
                while (i < lines.size) {
                    val anchor = lines[i].first
                    var j = i + 1
                    while (j < lines.size && lines[j].first.centerY() - anchor.centerY() <= anchor.height() / 2) j++
                    val parts = lines.subList(i, j).sortedBy { it.first.left }
                    val y = parts.map { it.first.centerY() }.average().toInt()
                    val h = parts.maxOf { it.first.height() }
                    add(Row(offset + y * scale, h * scale, minOf(y, bitmap.height - y),
                        parts.joinToString(" ") { it.second }))
                    i = j
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
