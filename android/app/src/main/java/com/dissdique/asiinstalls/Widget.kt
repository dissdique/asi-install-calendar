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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import kotlin.concurrent.thread

class InstallWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { draw(c); SyncJob.now(c); SyncJob.schedule(c) }
    override fun onReceive(c: Context, i: Intent) { super.onReceive(c, i); if (i.action == REFRESH) { draw(c, "Refreshing…"); SyncJob.now(c) } }

    companion object {
        const val REFRESH = "com.dissdique.asiinstalls.REFRESH"
        fun draw(c: Context, status: String? = null) {
            val m = AppWidgetManager.getInstance(c); val ids = m.getAppWidgetIds(ComponentName(c, InstallWidget::class.java))
            if (ids.isEmpty()) return
            val im = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val ready = Store.ready(c)
            val app = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java), im)
            for (id in ids) {
                val v = RemoteViews(c.packageName, R.layout.widget)
                v.setTextViewText(R.id.w_status, status ?: Store.status(c))
                v.setTextViewText(R.id.w_empty, if (!ready) "Tap to set up" else "Nothing scheduled in the next 2 weeks")
                v.setOnClickPendingIntent(R.id.w_empty, app)
                v.setOnClickPendingIntent(R.id.w_head, if (!ready) app else PendingIntent.getActivity(c, 2, Intent(c, OpenActivity::class.java), im))
                v.setOnClickPendingIntent(R.id.w_refresh, PendingIntent.getBroadcast(c, 3, Intent(c, InstallWidget::class.java).setAction(REFRESH), im))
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
        override fun onDataSetChanged() { rows = Rows.of(applicationContext) }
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
