package com.dissdique.asiinstalls

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.dissdique.asiinstalls.Monday.str
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/** label/value facts plus lines underneath (subitems or trips) */
class Block(val id: String, val title: String, val group: String, val facts: List<Pair<String, String>>, val kids: List<Pair<String, String>>)
class Details(val teams: List<Pair<String, String>>, val job: Block?, val workOrders: List<Block>, val jobNo: String)

/** Production and install details for one job. Read-only. */
object JobDetails {
    private val TEAMS = setOf("Fabrication", "Forms", "Intouch", "CNC", "Laser", "Cardboard Template", "Paper Template", "Template Cardboard or Paper",
        "Paint", "3D Form", "SwissQ", "Intac", "Vinyl Graphics", "Flat Bed", "Paper Inserts", "LED/ Lighting Assembly", "Assembly")
    private const val CV = "column_values{ type text column{ title } }"

    /** Same rule as the web calendar: first 5-digit number in the name, else a 4 to 6 digit one. */
    fun jobNumber(n: String) = (Regex("(?:^|\\D)(\\d{5})(?!\\d)").find(n) ?: Regex("(?:^|\\D)(\\d{4,6})(?!\\d)").find(n))?.groupValues?.get(1) ?: ""

    fun load(token: String, item: String, name: String): Details {
        val no = jobNumber(name)
        val wip = if (item.isNotEmpty() && item.all { it.isDigit() })
            Monday.api(token, "query{ items(ids:[$item]){ id name $CV subitems{ id name $CV } } }").getJSONArray("items").list().firstOrNull() else null
        val wo = if (no.isEmpty()) emptyList() else Monday.api(token, "query{ boards(ids:[$WO_BOARD]){ items_page(limit:10, query_params:{rules:[{column_id:\"name\", compare_value:[\"$no\"], operator:contains_text}]}){ items{ id name group{ title } $CV subitems{ id name $CV } } } } }")
            .getJSONArray("boards").list().firstOrNull()?.getJSONObject("items_page")?.getJSONArray("items")?.list()
            ?: throw ApiError("Your monday account can't open the install board")
        return build(wip, wo, no)
    }
    private fun vals(o: JSONObject) = o.getJSONArray("column_values").list()
        .map { Triple(it.optJSONObject("column")?.str("title") ?: "", it.str("text"), it.str("type")) }
        .filter { it.second.isNotEmpty() && it.second.lowercase() != "pm/ sales please select" }
    private fun date(s: String) = day(s)?.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)) ?: s
    private fun JSONObject.kids() = optJSONArray("subitems")?.list() ?: emptyList()

    fun build(wip: JSONObject?, wo: List<JSONObject>, no: String): Details {
        val v = wip?.let { vals(it) } ?: emptyList()
        val job = wip?.let { w ->
            val facts = listOf("Target Completion", "Target Completion End", "Target Fab Date", "Ship/Install", "Scheduled?", "Project Manager", "Monday Meeting Report", "Important Info: Date all text here!!")
                .mapNotNull { t -> v.firstOrNull { it.first == t }?.let { t.substringBefore(":") to if (it.third == "date") date(it.second) else it.second } }
            Block(w.getString("id"), w.getString("name"), "", facts, w.kids().map { k ->
                k.getString("name") to vals(k).filter { it.first in TEAMS }.joinToString(" · ") { "${it.first}: ${it.second}" }.ifEmpty { "No team status" } })
        }
        val real = Regex("(^|\\D)$no(\\D|$)")     // not 121600 when looking for 12160
        val orders = wo.filter { real.containsMatchIn(it.getString("name")) }.map { w ->
            val x = vals(w)
            val facts = listOf("Status", "Location", "Project Manager", "Date", "Survey Status", "Survey Needs", "Rental Equipment Required", "Job 100% Complete?")
                .mapNotNull { t -> x.firstOrNull { it.first == t }?.let { t to if (it.third == "date") date(it.second) else it.second } }
            Block(w.getString("id"), w.getString("name"), w.optJSONObject("group")?.str("title") ?: "", facts, w.kids().map { k ->
                val s = vals(k)
                k.getString("name") to listOf("Status", "Date", "Installer(s)", "WO Completed?", "Reason...").mapNotNull { t -> s.firstOrNull { it.first == t }?.let {
                    when (t) { "Date" -> date(it.second); "WO Completed?" -> "WO completed: ${it.second}"; else -> it.second } } }
                    .joinToString(" · ").ifEmpty { "No status" } })
        }
        return Details(v.filter { it.first in TEAMS }.map { it.first to it.second }, job, orders, no)
    }

    fun sample(name: String): Details {
        fun cv(t: String, x: String, ty: String = "status") = JSONObject().put("type", ty).put("text", x).put("column", JSONObject().put("title", t))
        fun it(id: String, n: String, vararg c: JSONObject) = JSONObject().put("id", id).put("name", n).put("column_values", JSONArray(c.toList()))
        val soon = LocalDate.now().plusDays(1).toString(); val no = jobNumber(name)
        return build(it("1", name, cv("Target Completion", soon, "date"), cv("Ship/Install", "Install Project"), cv("CNC", "Done"), cv("Laser", "Working on it"),
                cv("Paint", "In Paint"), cv("Assembly", "Distributed to Production"), cv("Fabrication", ""))
            .put("subitems", JSONArray(listOf(it("11", "Punch item - lobby sign", cv("Laser", "Done"), cv("Paint", "In Paint"))))),
            listOf(it("2", "$no Sample install WO (Part 1)", cv("Status", "WO Produced"), cv("Location", "Baton Rouge"), cv("Rental Equipment Required", "Yes"))
                .put("group", JSONObject().put("title", "Ready for Installation"))
                .put("subitems", JSONArray(listOf(it("21", "$no Trip #1", cv("Status", "Scheduled"), cv("Date", soon, "date"), cv("Installer(s)", "Pat Sample")))))), no)
    }
}

class JobActivity : Activity() {
    private var details: Details? = null
    private var error: String? = null
    private var install = false
    private val item by lazy { intent.getStringExtra("item") ?: "" }
    private val name by lazy { intent.getStringExtra("name") ?: "" }
    private val body by lazy { findViewById<LinearLayout>(R.id.j_body) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); setContentView(R.layout.job)
        install = Store.prefs(this).getBoolean("installTab", false)
        val mine = entries(); val first = mine.firstOrNull { it.end != null && it.end >= LocalDate.now() } ?: mine.lastOrNull()
        text(R.id.j_name, (if (mine.any { it.hot }) "🔥 " else "") + (if (first?.ship == true) "🚚 " else "") + name)
        text(R.id.j_sub, first?.let { listOf(it.region, span(it), it.who).filter { s -> s.isNotEmpty() }.joinToString(" · ") } ?: "")
        findViewById<View>(R.id.j_bar).setBackgroundColor(try { Color.parseColor(first?.color) } catch (e: Exception) { Color.parseColor("#9aa0b4") })
        findViewById<View>(R.id.j_close).setOnClickListener { finish() }
        findViewById<View>(R.id.j_open).apply { visibility = if (item.isEmpty()) View.GONE else View.VISIBLE; setOnClickListener { openItem(item, WIP_BOARD) } }
        findViewById<View>(R.id.j_prod).setOnClickListener { tab(false) }
        findViewById<View>(R.id.j_inst).setOnClickListener { tab(true) }
        load()
    }
    private fun entries() = Store.load(this).filter { if (item.isEmpty()) it.name == name else it.itemId == item }.sortedBy { it.start ?: LocalDate.MAX }
    private fun span(e: Entry): String {
        val f = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
        return if (e.start == null) "no date" else e.start.format(f) + if (e.end != null && e.end > e.start) " – " + e.end.format(f) else ""
    }
    private fun tab(i: Boolean) { install = i; Store.prefs(this).edit().putBoolean("installTab", i).apply(); show() }
    private fun openItem(id: String, board: String) {
        if (Store.sample(this)) Toast.makeText(this, "Sample job: a real one opens in monday", Toast.LENGTH_LONG).show() else OpenActivity.open(this, id, board)
    }
    private fun load() {
        details = null; error = null; show()
        thread {
            try { details = if (Store.sample(this)) (if (item.isEmpty()) JobDetails.build(null, emptyList(), JobDetails.jobNumber(name)) else JobDetails.sample(name)) else JobDetails.load(Store.token(this) ?: throw ApiError("Enter your monday token in the app"), item, name) }
            catch (e: Exception) { error = (e as? ApiError)?.message ?: "Can't reach monday" }
            runOnUiThread { if (!isDestroyed) show() }
        }
    }

    private fun text(id: Int, s: String) { findViewById<TextView>(id).text = s }
    private fun add(s: String, size: Float = 15f, color: Int = R.color.text, bold: Boolean = false, top: Int = 0, click: (() -> Unit)? = null) {
        val d = resources.displayMetrics.density
        body.addView(TextView(this).apply {
            text = s; textSize = size; setTextColor(getColor(color)); if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, ((top + 3) * d).toInt(), 0, (3 * d).toInt())
            if (click != null) { minHeight = (48 * d).toInt(); gravity = android.view.Gravity.CENTER_VERTICAL; setOnClickListener { click() } }
        }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    private fun head(s: String) = add(s, 13f, R.color.muted, true, 14)
    private fun fact(l: String, v: String) {
        val row = LinearLayout(this); val p = (4 * resources.displayMetrics.density).toInt(); row.setPadding(0, p, 0, p)
        row.addView(TextView(this).apply { text = l; textSize = 15f; setTextColor(getColor(R.color.muted)) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply { text = v; textSize = 15f; setTextColor(getColor(R.color.text)) }, LinearLayout.LayoutParams(0, -2, 1.3f))
        body.addView(row)
    }
    private fun kids(title: String, l: List<Pair<String, String>>) {
        if (l.isEmpty()) return
        head("$title (${l.size})"); l.forEach { add(it.first, top = 4); add(it.second, 13f, R.color.muted) }
    }
    private fun show() {
        for ((id, on) in listOf(R.id.j_prod to !install, R.id.j_inst to install)) findViewById<TextView>(id).apply {
            isSelected = on; setTextColor(getColor(if (on) R.color.bg else R.color.text)); setBackgroundColor(if (on) getColor(R.color.accent) else Color.TRANSPARENT) }
        body.removeAllViews()
        val d = details
        if (install) {
            head("SCHEDULED INSTALLS"); val l = entries().filter { !it.ship && it.start != null }
            if (l.isEmpty()) add("None on the install calendar") else l.forEach { fact(span(it), it.who.ifEmpty { "No installer listed" }) }
        }
        when {
            error != null -> { add("⚠ $error", top = 10); add("Try again", color = R.color.accent, bold = true) { load() } }
            d == null -> add("Loading from monday…", color = R.color.muted, top = 10)
            install && d.jobNo.isEmpty() -> add("No job number in the name, so no install work order could be found.", top = 10)
            install && d.workOrders.isEmpty() -> add("No install work order found for ${d.jobNo}.", top = 10)
            install -> d.workOrders.forEach { w ->
                head("INSTALL WORK ORDER"); add(w.title, bold = true)
                if (w.group.isNotEmpty()) fact("Group", w.group)
                w.facts.forEach { fact(it.first, it.second) }; kids("TRIPS / SUBITEMS", w.kids)
                add("Open work order in monday", color = R.color.accent, bold = true) { openItem(w.id, WO_BOARD) }
            }
            d.job == null -> add(if (name.startsWith(SKULL)) "$SKULL Placeholder only. It's on the schedule but not on ASI Production WIP or the Install board." else "This isn't linked to a job on ASI Production WIP.", top = 10)
            else -> {
                d.job.facts.forEach { fact(it.first, it.second) }
                head("TEAMS"); if (d.teams.isEmpty()) add("No team statuses set") else d.teams.forEach { fact(it.first, it.second) }
                kids("SUBITEMS", d.job.kids)
            }
        }
    }
}
