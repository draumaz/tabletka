package xyz.draumaz.tabletka.data.io

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.design.labelRes
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.formatDose
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun Resources.reportLabels() = ReportLabels(
    notice = getString(R.string.report_notice),
    interactions = getString(R.string.report_interactions),
    sessions = getString(R.string.report_sessions),
    note = getString(R.string.note),
    unknownAmount = getString(R.string.unknown_amount),
    route = { getString(it.labelRes) },
)

/** Generates a clean paginated clinical PDF report via Android's built-in PdfDocument API. */
object PdfReportWriter {
    private const val PAGE_W = 595 // A4 pt
    private const val PAGE_H = 842
    private const val MARGIN = 44f

    fun write(
        output: OutputStream,
        resources: Resources,
        sessions: List<Session>,
        interactions: List<String>,
    ) {
        val labels = resources.reportLabels()
        val doc = PdfDocument()
        val titlePaint = Paint().apply { color = Color.rgb(40, 20, 71); textSize = 20f; isFakeBoldText = true; isAntiAlias = true }
        val h2Paint = Paint().apply { color = Color.rgb(104, 64, 173); textSize = 13f; isFakeBoldText = true; isAntiAlias = true }
        val bodyPaint = Paint().apply { color = Color.rgb(33, 28, 41); textSize = 10f; isAntiAlias = true }
        val mutedPaint = Paint().apply { color = Color.rgb(105, 98, 118); textSize = 9f; isAntiAlias = true }
        val linePaint = Paint().apply { color = Color.rgb(220, 214, 232); strokeWidth = 1f }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
        var canvas: Canvas = page.canvas
        var y = MARGIN + 20f

        fun newPage() {
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNum).create())
            canvas = page.canvas
            y = MARGIN + 12f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > PAGE_H - MARGIN) newPage()
        }

        canvas.drawText(resources.getString(R.string.report_title), MARGIN, y, titlePaint)
        y += 18f
        canvas.drawText(resources.getString(R.string.report_generated, fmt.format(Date())) + " · " + labels.notice, MARGIN, y, mutedPaint)
        y += 14f
        canvas.drawLine(MARGIN, y, PAGE_W - MARGIN, y, linePaint)
        y += 18f

        if (interactions.isNotEmpty()) {
            canvas.drawText("${labels.interactions} (${interactions.size})", MARGIN, y, h2Paint)
            y += 15f
            for (line in interactions) {
                ensureSpace(14f)
                canvas.drawText("• ${line.take(95)}", MARGIN + 6f, y, bodyPaint)
                y += 13f
            }
            y += 8f
        }

        canvas.drawText("${labels.sessions} (${sessions.size})", MARGIN, y, h2Paint)
        y += 16f

        for (s in sessions.sortedByDescending { it.startDateMs }) {
            ensureSpace(32f)
            val heading = s.title?.takeIf { it.isNotBlank() } ?: fmt.format(Date(s.startDateMs))
            val entries = resources.getQuantityString(R.plurals.entries, s.doses.size, s.doses.size)
            canvas.drawText("$heading ($entries)", MARGIN, y, Paint(bodyPaint).apply { isFakeBoldText = true })
            y += 13f
            for (d in s.doses.sortedBy { it.timestampMs }) {
                ensureSpace(14f)
                val amt = if (d.isUnknownDose) labels.unknownAmount else formatDose(d.amount, d.unit, d.isApproximate, d.amountDeviation)
                val note = d.notes?.takeIf { it.isNotBlank() }?.let { " · ${it.take(40)}" }.orEmpty()
                canvas.drawText("${fmt.format(Date(d.timestampMs))}  ${d.substance}  —  $amt  (${labels.route(d.route)})$note", MARGIN + 10f, y, bodyPaint)
                y += 12f
            }
            for (n in s.notes.sortedBy { it.timestampMs }) {
                ensureSpace(13f)
                canvas.drawText("${labels.note} ${fmt.format(Date(n.timestampMs))}: ${n.text.take(80)}", MARGIN + 10f, y, mutedPaint)
                y += 12f
            }
            y += 8f
        }

        doc.finishPage(page)
        doc.writeTo(output)
        doc.close()
    }
}
