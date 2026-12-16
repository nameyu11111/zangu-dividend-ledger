package com.zangu.ledger.data.exchange

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.zangu.ledger.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 年度红利税报告：全部在本机生成，不上传任何数据。
 *
 * 报告口径：
 * - 税前金额 = 每股派息 × 计息股数
 * - 税额 = 税前 - 税后到账
 * - 按到账日期所属年度汇总
 */
class TaxReport(private val db: AppDatabase, private val market: com.zangu.ledger.domain.model.Exchange = com.zangu.ledger.domain.model.Exchange.CN) {

    data class Row(
        val year: String,
        val code: String,
        val name: String,
        val payDate: String,
        val exDate: String,
        val perShare: Double,
        val shares: Double,
        val gross: Double,
        val taxRate: Double,
        val tax: Double,
        val net: Double,
        val source: String
    )

    data class YearSummary(
        val year: String,
        val count: Int,
        val gross: Double,
        val tax: Double,
        val net: Double
    )

    fun loadRows(): List<Row> = runBlocking { db.dividendDao().all() }
        .filter { com.zangu.ledger.domain.model.Exchange.from(it.code) == market }
        .sortedWith(compareBy({ it.payDate }, { it.code }))
        .map { d ->
            val gross = d.perShare * d.shares
            Row(
                year = d.payDate.take(4),
                code = d.code,
                name = d.name,
                payDate = d.payDate,
                exDate = d.exDate,
                perShare = d.perShare,
                shares = d.shares,
                gross = gross,
                taxRate = d.taxRate,
                tax = (gross - d.net).coerceAtLeast(0.0),
                net = d.net,
                source = d.source
            )
        }

    fun summaries(rows: List<Row>): List<YearSummary> =
        rows.groupBy { it.year }.entries.sortedByDescending { it.key }.map { (year, list) ->
            YearSummary(
                year = year,
                count = list.size,
                gross = list.sumOf { it.gross },
                tax = list.sumOf { it.tax },
                net = list.sumOf { it.net }
            )
        }

    fun csv(rows: List<Row> = loadRows()): ByteArray {
        val sb = StringBuilder("\uFEFF")
        sb.append("年度红利税报告 · ${market.title} ${market.currency}\n")
        sb.append("生成时间,").append(stamp()).append('\n')
        sb.append('\n')
        sb.append("年度汇总\n")
        sb.append("年度,笔数,税前金额,税额,税后金额\n")
        summaries(rows).forEach { s ->
            sb.append(listOf(s.year, s.count, money(s.gross), money(s.tax), money(s.net))
                .joinToString(",") { escape(it.toString()) }).append('\n')
        }
        sb.append('\n')
        sb.append("逐笔明细\n")
        sb.append("年度,代码,名称,到账日期,除权日期,每股派息,持有股数,税前金额,税率%,税额,税后金额,来源\n")
        rows.forEach { r ->
            sb.append(
                listOf(
                    r.year, r.code, r.name, r.payDate, r.exDate,
                    num(r.perShare, 4), java.math.BigDecimal.valueOf(r.shares).stripTrailingZeros().toPlainString(), money(r.gross),
                    num(r.taxRate, 2), money(r.tax), money(r.net), r.source
                ).joinToString(",") { escape(it.toString()) }
            ).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun pdf(rows: List<Row> = loadRows()): ByteArray {
        val doc = PdfDocument()
        val out = ByteArrayOutputStream()
        val titlePaint = paint(18f, true)
        val sectionPaint = paint(13f, true)
        val bodyPaint = paint(8.5f, false)
        val boldPaint = paint(8.5f, true)
        val smallPaint = paint(8f, false)
        val linePaint = Paint().apply {
            color = Color.rgb(210, 216, 224)
            strokeWidth = 0.6f
        }

        var pageNo = 0
        var page: PdfDocument.Page? = null

        fun newPage(title: String) {
            page?.let { doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
            page = p
            val c = p.canvas
            c.drawColor(Color.WHITE)
            c.drawText("攒股收息 · 年度红利税报告 · ${market.title} ${market.currency}", 32f, 38f, titlePaint)
            if (title.isNotBlank()) c.drawText(title, 32f, 58f, sectionPaint)
            c.drawText("生成时间 ${stamp()}", 32f, 75f, smallPaint)
        }

        fun tableHeader(c: Canvas, y: Float): Float {
            c.drawText("代码", 32f, y, boldPaint)
            c.drawText("名称", 74f, y, boldPaint)
            c.drawText("到账日", 196f, y, boldPaint)
            c.drawText("税前", 268f, y, boldPaint)
            c.drawText("税率", 330f, y, boldPaint)
            c.drawText("税额", 386f, y, boldPaint)
            c.drawText("税后", 446f, y, boldPaint)
            c.drawLine(32f, y + 4f, 563f, y + 4f, linePaint)
            return y + 16f
        }

        newPage("年度汇总")
        var y = 104f
        page!!.canvas.drawText("年度", 32f, y, boldPaint)
        page!!.canvas.drawText("笔数", 90f, y, boldPaint)
        page!!.canvas.drawText("税前金额", 150f, y, boldPaint)
        page!!.canvas.drawText("税额", 270f, y, boldPaint)
        page!!.canvas.drawText("税后金额", 360f, y, boldPaint)
        page!!.canvas.drawLine(32f, y + 4f, 520f, y + 4f, linePaint)
        y += 18f
        val sums = summaries(rows)
        if (sums.isEmpty()) {
            page!!.canvas.drawText("暂无分红记录", 32f, y, bodyPaint)
            y += 22f
        } else {
            sums.forEach { s ->
                page!!.canvas.drawText(s.year, 32f, y, bodyPaint)
                page!!.canvas.drawText(s.count.toString(), 90f, y, bodyPaint)
                page!!.canvas.drawText(money(s.gross), 150f, y, bodyPaint)
                page!!.canvas.drawText(money(s.tax), 270f, y, bodyPaint)
                page!!.canvas.drawText(money(s.net), 360f, y, bodyPaint)
                y += 17f
            }
            y += 12f
            page!!.canvas.drawText(
                "合计：${rows.size} 笔 · 税前 ${money(rows.sumOf { it.gross })} · " +
                        "税额 ${money(rows.sumOf { it.tax })} · 税后 ${money(rows.sumOf { it.net })}",
                32f, y, boldPaint
            )
            y += 26f
        }

        page!!.canvas.drawText("逐笔明细", 32f, y, sectionPaint)
        y += 20f
        y = tableHeader(page!!.canvas, y)
        rows.forEach { r ->
            if (y > 800f) {
                newPage("逐笔明细（续）")
                y = 100f
                y = tableHeader(page!!.canvas, y)
            }
            page!!.canvas.drawText(r.code, 32f, y, bodyPaint)
            page!!.canvas.drawText(r.name.take(10), 74f, y, bodyPaint)
            page!!.canvas.drawText(r.payDate, 196f, y, bodyPaint)
            page!!.canvas.drawText(money(r.gross), 268f, y, bodyPaint)
            page!!.canvas.drawText(num(r.taxRate, 1) + "%", 330f, y, bodyPaint)
            page!!.canvas.drawText(money(r.tax), 386f, y, bodyPaint)
            page!!.canvas.drawText(money(r.net), 446f, y, bodyPaint)
            y += 17f
        }

        page?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    private fun paint(size: Float, bold: Boolean): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(21, 32, 51)
        textSize = size
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun money(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun num(v: Double, digits: Int): String = String.format(Locale.US, "%.${digits}f", v)
    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
    private fun escape(v: String): String =
        if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v
}
