package xyz.draumaz.tabletka.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.BundleCompat
import xyz.draumaz.tabletka.MainActivity
import xyz.draumaz.tabletka.R
import xyz.draumaz.tabletka.data.store.JournalState
import xyz.draumaz.tabletka.design.Mode
import xyz.draumaz.tabletka.design.labelRes
import xyz.draumaz.tabletka.design.paletteScheme
import xyz.draumaz.tabletka.domain.SubstanceCategory
import xyz.draumaz.tabletka.domain.doseFormatted
import xyz.draumaz.tabletka.engine.BodyLevelsEngine
import xyz.draumaz.tabletka.engine.DoseProjection
import xyz.draumaz.tabletka.engine.SessionProjection
import xyz.draumaz.tabletka.engine.SubstanceColorEngine
import xyz.draumaz.tabletka.engine.phaseAt
import xyz.draumaz.tabletka.features.journal.ActiveChart
import xyz.draumaz.tabletka.features.journal.activeChartColor
import xyz.draumaz.tabletka.features.journal.buildSessionChart
import xyz.draumaz.tabletka.features.journal.sessionTimeLabel
import xyz.draumaz.tabletka.settings.PreferenceStore
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Each update builds fresh views. No journal snapshot is written to preferences or the widget intents. */
internal class WidgetCard(private val context: Context, private val state: JournalState?, private val now: Long) {
    private val config = context.resources.configuration
    private val prefs = PreferenceStore(context).value
    private val dark = when (prefs.mode) {
        Mode.Light -> false
        Mode.Dark -> true
        Mode.System -> config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val colors = paletteScheme(context, prefs.palette, dark)
    private val ink = colors.onPrimaryContainer.toArgb()
    private val active = state?.activeNow.orEmpty()
    private val summaries = state?.summaries.orEmpty().associateBy { it.normName }
    private fun category(name: String) = summaries[name.trim().lowercase(Locale.ROOT)]?.category ?: SubstanceCategory.OTHER
    private fun halfLife(name: String) = summaries[name.trim().lowercase(Locale.ROOT)]?.halfLifeMinutes
    private val latest = BodyLevelsEngine.latestActiveDose(active)
    private val rows = active.sortedByDescending { it.lastDose.id == latest?.id }.map {
        val dose = it.lastDose
        it to DoseProjection(dose, state?.effectProfiles?.get(dose.id), halfLife(it.substance), category(it.substance)).phases
    }
    private val graph = if (state == null || latest == null) null else {
        state.sessions.find { session -> session.doses.any { it.id == latest.id } }?.let { session ->
            val projection = SessionProjection(session, ::category, ::halfLife, state.effectProfiles)
            val mode = projection.initialMode(state.profile.timelineCurveMode, now)
            val chart = buildSessionChart(projection, colors, mode, onHero = true)
            ActiveChart(session, projection, chart, latest.id, colors.onPrimaryContainer, colors.primaryContainer)
        }
    }
    val refreshAt = nextWidgetRefresh(now, rows.flatMap { it.second }, active.isNotEmpty(),
        state?.doses?.any { now - it.timestampMs in 0..3_600_000L } == true)

    fun views(options: Bundle): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31 && graph != null) {
            val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES,
                SizeF::class.java).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(4)
            if (sizes.isNotEmpty()) {
                return RemoteViews(sizes.associateWith {
                    render(WidgetLayout(it.width.roundToInt(), it.height.roundToInt(), rows.size, config.fontScale), sizes.size)
                })
            }
        }
        val wide = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val width = options.getInt(if (wide) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
        val height = options.getInt(if (wide) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
        return render(WidgetLayout(width, height, rows.size, config.fontScale), 1)
    }

    private fun open(destination: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, "tabletka://$destination".toUri(), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun render(layout: WidgetLayout, sizes: Int) = RemoteViews(context.packageName, R.layout.widget_active_now).apply {
        setInt(R.id.widget_surface, "setColorFilter", colors.primaryContainer.toArgb())
        setTextViewText(R.id.widget_title, context.getString(R.string.active_now))
        setTextColor(R.id.widget_title, ink)
        setOnClickPendingIntent(R.id.widget_card, open(if (graph == null) "journal" else "active"))
        // Hosts can reapply this layout in place. Reset every optional view, including on lock.
        setViewVisibility(R.id.widget_quick_log, if (state != null) View.VISIBLE else View.GONE)
        if (state != null) {
            setContentDescription(R.id.widget_quick_log, context.getString(R.string.log_dose))
            setInt(R.id.widget_quick_log, "setColorFilter", ink)
            setOnClickPendingIntent(R.id.widget_quick_log, open("quicklog"))
        }
        val showRefresh = state != null && layout.width >= 205
        setViewVisibility(R.id.widget_refresh, if (showRefresh) View.VISIBLE else View.GONE)
        if (showRefresh) {
            val time = DateFormat.getTimeFormat(context).format(Date(now))
            setInt(R.id.widget_refresh_icon, "setColorFilter", ink)
            setTextColor(R.id.widget_clock, ink)
            setTextViewText(R.id.widget_clock, time)
            setViewVisibility(R.id.widget_clock, if (layout.showTime) View.VISIBLE else View.GONE)
            setContentDescription(R.id.widget_refresh, context.getString(R.string.widget_updated, time))
            setOnClickPendingIntent(R.id.widget_refresh, ActiveNowWidget.refreshAction(context))
        }
        removeAllViews(R.id.widget_entries)
        setViewVisibility(R.id.widget_footer, View.GONE)
        setViewVisibility(R.id.widget_axis, View.GONE)
        if (graph == null) {
            setViewVisibility(R.id.widget_graph, View.GONE)
            setImageViewBitmap(R.id.widget_graph, null)
            setContentDescription(R.id.widget_graph, null)
            setTextViewText(R.id.widget_start, "")
            setTextViewText(R.id.widget_end, "")
            setTextViewText(R.id.widget_more, "")
            setViewVisibility(R.id.widget_message, View.VISIBLE)
            setTextColor(R.id.widget_message, ink)
            setTextViewText(R.id.widget_message, context.getString(if (state == null) R.string.widget_private else R.string.widget_empty))
            return@apply
        }
        setViewVisibility(R.id.widget_message, View.GONE)
        setViewVisibility(R.id.widget_graph, View.VISIBLE)
        setImageViewBitmap(R.id.widget_graph, plot(graph, layout, sizes))
        if (layout.showAxis) {
            val zone = ZoneId.systemDefault()
            setViewVisibility(R.id.widget_axis, View.VISIBLE)
            setTextColor(R.id.widget_start, ink)
            setTextColor(R.id.widget_end, ink)
            setTextViewText(R.id.widget_start, sessionTimeLabel(graph.start, graph.start, zone))
            setTextViewText(R.id.widget_end, sessionTimeLabel(graph.endAt(now), graph.start, zone))
        }
        val caption = graph.track?.let { track ->
            val clock = DateFormat.getTimeFormat(context)
            context.getString(R.string.chart_phases, track.line.label) + ", " + track.phases.joinToString {
                "${context.getString(it.phase.labelRes)} ${clock.format(Date(it.startMs))}"
            }
        }
        setContentDescription(R.id.widget_graph, caption)
        for ((level, windows) in rows.take(layout.rows)) {
            val row = RemoteViews(context.packageName, R.layout.widget_active_entry)
            val color = colors.activeChartColor(Color(SubstanceColorEngine.argbFor(level.substance, category(level.substance))))
            val phase = windows.phaseAt(now)?.phase?.let { context.getString(it.labelRes) } ?: context.getString(R.string.amount_only)
            row.setTextColor(R.id.widget_dot, color.toArgb())
            row.setTextColor(R.id.widget_name, ink)
            row.setTextColor(R.id.widget_phase, ink)
            row.setTextColor(R.id.widget_amount, ink)
            row.setTextViewText(R.id.widget_name, level.substance)
            row.setTextViewText(R.id.widget_phase, phase)
            row.setTextViewText(R.id.widget_amount, "≈${level.remainingAmount.doseFormatted()} ${level.unit}")
            row.setViewVisibility(R.id.widget_amount, if (layout.showAmounts) View.VISIBLE else View.GONE)
            for (id in listOf(R.id.widget_name, R.id.widget_phase, R.id.widget_amount)) {
                row.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, (if (id == R.id.widget_name) 13f else 12f) * config.fontScale.coerceAtMost(1.3f))
            }
            addView(R.id.widget_entries, row)
        }
        if (layout.footer && (layout.showNotice || layout.more > 0)) {
            setViewVisibility(R.id.widget_footer, View.VISIBLE)
            setTextColor(R.id.widget_notice, ink)
            setTextColor(R.id.widget_more, ink)
            setTextViewText(R.id.widget_notice, if (layout.showNotice) context.getString(R.string.widget_estimates) else "")
            setTextViewText(R.id.widget_more, if (layout.more > 0)
                context.resources.getQuantityString(R.plurals.widget_more, layout.more, layout.more) else "")
        }
    }

    private fun plot(chart: ActiveChart, layout: WidgetLayout, sizes: Int): android.graphics.Bitmap {
        // Bound total image memory across the host's portrait and landscape variants.
        val density = minOf(context.resources.displayMetrics.density,
            sqrt(480_000f / (layout.graphWidth * layout.graphHeight * sizes)))
        val width = (density * layout.graphWidth).roundToInt()
        val height = (density * layout.graphHeight).roundToInt()
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) {
            inset(8.dp.toPx(), 4.dp.toPx()) { chart.draw(this, now) }
        }
        return bitmap.asAndroidBitmap()
    }
}
