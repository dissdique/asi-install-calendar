package com.dissdique.asiinstalls

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private var rows: List<Row> = emptyList()
    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(p: Int) = rows[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (rows[p] is Row.Day) 0 else 1
        override fun isEnabled(p: Int) = rows[p] is Row.Job
        override fun getView(p: Int, old: View?, parent: ViewGroup): View {
            val v = old ?: layoutInflater.inflate(if (rows[p] is Row.Day) R.layout.row_day else R.layout.row_job, parent, false)
            when (val r = rows[p]) {
                is Row.Day -> (v as TextView).text = r.text
                is Row.Job -> {
                    v.findViewById<TextView>(R.id.r_name).text = r.name; v.findViewById<TextView>(R.id.r_sub).text = r.sub
                    v.findViewById<View>(R.id.r_bar).setBackgroundColor(r.color)
                }
            }
            return v
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); setContentView(R.layout.main)
        val p = Store.prefs(this)
        findViewById<ListView>(R.id.m_list).apply {
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> (rows.getOrNull(i) as? Row.Job)?.let { startActivity(Intent(this@MainActivity, JobActivity::class.java).putExtra("item", it.itemId).putExtra("name", it.raw)) } }
        }
        fun check(id: Int, key: String, def: Boolean) = findViewById<CheckBox>(id).apply {
            isChecked = p.getBoolean(key, def)
            setOnCheckedChangeListener { _, on -> p.edit().putBoolean(key, on).apply(); show(); InstallWidget.draw(this@MainActivity) }
        }
        check(R.id.m_ship, "ship", true); check(R.id.m_hot, "hotOnly", false)
        click(R.id.m_refresh) { refresh() }
        click(R.id.m_cal) { OpenActivity.open(this, null) }
        click(R.id.m_save) {
            val box = findViewById<EditText>(R.id.m_token); val t = box.text.toString().trim()
            if (t.length < 20) toast("Paste the whole token first") else { Store.setToken(this, t); box.setText(""); refresh() }
        }
        click(R.id.m_sample) { p.edit().putBoolean("sample", true).apply(); refresh() }
        click(R.id.m_signout) { Store.signOut(this); show(); InstallWidget.draw(this) }
        click(R.id.m_pin) {
            val m = AppWidgetManager.getInstance(this)
            if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(this, InstallWidget::class.java), null, null))
                toast("Press and hold the home screen, then Widgets, then ASI Installs")
        }
    }
    override fun onResume() { super.onResume(); show(); if (Store.ready(this)) refresh() }

    private fun click(id: Int, f: () -> Unit) = findViewById<View>(id).setOnClickListener { f() }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun refresh() {
        findViewById<TextView>(R.id.m_status).text = "Updating…"; val c = applicationContext
        thread { if (Store.ready(c)) Store.refresh(c); InstallWidget.draw(c); runOnUiThread { if (!isDestroyed) show() } }
    }
    private fun show() {
        val ready = Store.ready(this)
        findViewById<View>(R.id.m_setup).visibility = if (ready) View.GONE else View.VISIBLE
        findViewById<View>(R.id.m_tools).visibility = if (ready) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.m_signout).apply { visibility = if (ready) View.VISIBLE else View.GONE
            text = if (Store.sample(context)) "Leave sample mode" else "Remove token" }
        findViewById<TextView>(R.id.m_status).text = Store.status(this).ifEmpty { "Next 2 weeks" }
        rows = if (ready) Rows.of(this) else emptyList(); adapter.notifyDataSetChanged()
    }
}
