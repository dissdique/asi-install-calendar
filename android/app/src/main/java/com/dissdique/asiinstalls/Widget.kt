package com.dissdique.asiinstalls

import android.app.Activity
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.concurrent.thread

/** Which view is showing (0 list, 1 week, 2 month) and how far it has been paged. Paging goes back to now each new day. */
class ViewState(c: Context, private val id: String) {
    private val p = Store.prefs(c)
    var mode: Int get() = p.getInt("mode$id", 0); set(v) { p.edit().putInt("mode$id", v).putInt("off$id", 0).apply() }
    var offset: Int
        get() = if (p.getString("day$id", "") == LocalDate.now().toString()) p.getInt("off$id", 0) else 0
        set(v) { p.edit().putInt("off$id", v).putString("day$id", LocalDate.now().toString()).apply() }
    val monday: LocalDate get() = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong())
    val month: YearMonth get() = YearMonth.now().plusMonths(offset.toLong())
    fun title(): String { val f = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        return when (mode) { 1 -> monday.format(f) + " – " + monday.plusDays(6).format(f); 2 -> month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)); else -> "ASI Installs" } }
    fun rows(c: Context) = if (mode == 1) Rows.week(c, monday) else Rows.of(c)
}

/** The month grid, used by both the widget and the app. Tapping a day opens that week in the app. */
object MonthGrid {
    fun draw(c: Context, ym: YearMonth, max: Int): RemoteViews {
        val pk = c.packageName; val all = Rows.shown(c); val today = LocalDate.now()
        val from = ym.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); val cols = if (Rows.weekend(all, ym.atDay(1), ym.atEndOfMonth())) 7 else 5
        val root = RemoteViews(pk, R.layout.month); root.removeAllViews(R.id.g_root)
        val head = RemoteViews(pk, R.layout.month_head)
        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").take(cols).forEach { d -> head.addView(R.id.g_row, RemoteViews(pk, R.layout.month_dow).apply { setTextViewText(R.id.g_dow, d) }) }
        root.addView(R.id.g_root, head)
        var w = from
        while (w <= ym.atEndOfMonth()) {
            val days = (0L until cols).map { w.plusDays(it) }; w = w.plusWeeks(1)
            if (days.none { YearMonth.from(it) == ym }) continue            // a first or last week that is only a weekend
            val row = RemoteViews(pk, R.layout.month_row)
            for (d in days) {
                val cell = RemoteViews(pk, R.layout.month_cell); val inside = YearMonth.from(d) == ym
                cell.setTextViewText(R.id.g_num, if (inside) "${d.dayOfMonth}" else d.format(DateTimeFormatter.ofPattern("MMM d", Locale.US)))
                if (d == today) { cell.setInt(R.id.g_num, "setBackgroundColor", c.getColor(R.color.accent)); cell.setTextColor(R.id.g_num, c.getColor(R.color.bg)) }
                val jobs = Rows.on(all, d); val fit = if (jobs.size > max) max - 1 else max
                for (e in jobs.take(fit)) cell.addView(R.id.g_cell, RemoteViews(pk, R.layout.month_chip).apply {
                    val col = try { Color.parseColor(e.color) } catch (x: Exception) { Color.parseColor("#9aa0b4") }
                    setTextViewText(R.id.g_chip, (if (e.hot) "🔥" else "") + (if (e.name.startsWith(SKULL) && JobDetails.jobNumber(e.name).isNotEmpty()) SKULL else "") + JobDetails.jobNumber(e.name).ifEmpty { e.name })
                    setInt(R.id.g_chip, "setBackgroundColor", col)
                    setTextColor(R.id.g_chip, if (Color.luminance(col) > 0.3f) Color.BLACK else Color.WHITE)
                })
                if (jobs.size > fit) cell.addView(R.id.g_cell, RemoteViews(pk, R.layout.month_chip).apply { setTextViewText(R.id.g_chip, "+${jobs.size - fit} more"); setTextColor(R.id.g_chip, c.getColor(R.color.muted)) })
                cell.setOnClickPendingIntent(R.id.g_cell, PendingIntent.getActivity(c, 6, Intent(c, MainActivity::class.java).setData(Uri.parse("asi://week/$d"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                row.addView(R.id.g_row, cell)
            }
            root.addView(R.id.g_root, row)
        }
        return root
    }
}

class InstallWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { draw(c); SyncJob.now(c); SyncJob.schedule(c) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) { draw(c) }
    override fun onReceive(c: Context, i: Intent) {
        super.onReceive(c, i)
        val id = i.data?.lastPathSegment ?: return; val s = ViewState(c, id)
        when (i.action) {
            REFRESH -> { draw(c, "Refreshing…"); SyncJob.now(c) }
            VIEW -> { s.mode = (s.mode + 1) % 3; draw(c) }
            PREV -> { s.offset = s.offset - 1; draw(c) }
            NEXT -> { s.offset = s.offset + 1; draw(c) }
        }
    }

    companion object {
        private const val A = "com.dissdique.asiinstalls."
        const val REFRESH = A + "REFRESH"; const val VIEW = A + "VIEW"; const val PREV = A + "PREV"; const val NEXT = A + "NEXT"
        fun draw(c: Context, status: String? = null) {
            val m = AppWidgetManager.getInstance(c); val ids = m.getAppWidgetIds(ComponentName(c, InstallWidget::class.java))
            if (ids.isEmpty()) return
            val im = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val ready = Store.ready(c)
            val app = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java), im)
            for (id in ids) {
                val s = ViewState(c, "$id"); val month = ready && s.mode == 2; val v = RemoteViews(c.packageName, R.layout.widget)
                fun send(a: String) = PendingIntent.getBroadcast(c, 3, Intent(c, InstallWidget::class.java).setAction(a).setData(Uri.parse("asi://widget/$id")), im)
                v.setTextViewText(R.id.w_title, s.title()); v.setTextViewText(R.id.w_status, status ?: Store.status(c))
                v.setTextViewText(R.id.w_empty, if (!ready) "Tap to set up" else "Nothing scheduled in the next 2 weeks")
                v.setOnClickPendingIntent(R.id.w_empty, app)
                v.setOnClickPendingIntent(R.id.w_head, app)
                v.setOnClickPendingIntent(R.id.w_refresh, send(REFRESH)); v.setOnClickPendingIntent(R.id.w_view, send(VIEW))
                v.setOnClickPendingIntent(R.id.w_prev, send(PREV)); v.setOnClickPendingIntent(R.id.w_next, send(NEXT))
                v.setTextViewText(R.id.w_view, listOf("List", "Week", "Month")[s.mode] + " ▾")
                val nav = if (ready && s.mode > 0) View.VISIBLE else View.GONE
                v.setViewVisibility(R.id.w_prev, nav); v.setViewVisibility(R.id.w_next, nav)
                v.setViewVisibility(R.id.w_listbox, if (month) View.GONE else View.VISIBLE)
                v.setViewVisibility(R.id.w_month, if (month) View.VISIBLE else View.GONE)
                v.removeAllViews(R.id.w_month)
                if (month) {
                    val h = m.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 380)
                    v.addView(R.id.w_month, MonthGrid.draw(c, s.month, (((h - 70) / 5 - 14) / 14).coerceIn(1, 8)))
                }
                v.setRemoteAdapter(R.id.w_list, Intent(c, RowsService::class.java).setData(Uri.parse("asi://widget/$id")))
                v.setEmptyView(R.id.w_list, R.id.w_empty)
                val mut = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(c, 5,
                    Intent(c, JobActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK), mut))
                m.updateAppWidget(id, v)
            }
            m.notifyAppWidgetViewDataChanged(ids, R.id.w_list)
        }
    }
}

class RowsService : RemoteViewsService() {
    override fun onGetViewFactory(i: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var rows: List<Row> = emptyList()
        override fun onCreate() {}
        override fun onDestroy() {}
        override fun onDataSetChanged() { rows = ViewState(applicationContext, i.data?.lastPathSegment ?: "").rows(applicationContext) }
        override fun getCount() = rows.size
        override fun getViewTypeCount() = 2
        override fun getItemId(p: Int) = p.toLong()
        override fun hasStableIds() = false
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewAt(p: Int): RemoteViews = when (val r = rows.getOrNull(p)) {
            is Row.Job -> RemoteViews(packageName, R.layout.row_job).apply {
                setTextViewText(R.id.r_name, r.name); setTextViewText(R.id.r_sub, r.sub)
                setInt(R.id.r_bar, "setBackgroundColor", r.color)
                setOnClickFillInIntent(R.id.r_root, Intent().putExtra("item", r.itemId).putExtra("name", r.raw))
            }
            else -> RemoteViews(packageName, R.layout.row_day).apply { setTextViewText(R.id.r_day, (r as? Row.Day)?.text ?: "") }
        }
    }
}

/** Opens an item in monday, or the full calendar when there is no item. */
class OpenActivity : Activity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); open(this, intent.getStringExtra("item")); finish() }
    companion object {
        fun open(a: Activity, item: String?, board: String = WIP_BOARD) {
            val url = if (!item.isNullOrEmpty() && item.length > 5 && item.all { it.isDigit() })
                "https://asisignage-gang.monday.com/boards/$board/pulses/$item" else CALENDAR_URL
            try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
        }
    }
}

class SyncJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        thread { try { if (Store.ready(this)) Store.refresh(this); InstallWidget.draw(this) } finally { jobFinished(p, false) } }
        return true
    }
    override fun onStopJob(p: JobParameters) = true
    companion object {
        private fun js(c: Context) = c.getSystemService(JobScheduler::class.java)
        private fun b(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, SyncJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        fun now(c: Context) { js(c).schedule(b(c, 1).apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(true) }.build()) }
        fun schedule(c: Context) { if (js(c).getPendingJob(2) == null) js(c).schedule(b(c, 2).setPeriodic(30 * 60 * 1000L).setPersisted(true).build()) }
    }
}
