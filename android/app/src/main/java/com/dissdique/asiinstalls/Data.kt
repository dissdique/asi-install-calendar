package com.dissdique.asiinstalls

import android.content.Context
import android.graphics.Color
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

const val CALENDAR_URL = "https://dissdique.github.io/asi-install-calendar/"
const val WIP_BOARD = "9204266183"
const val INSTALL_BOARD = "18444022933"
const val WO_BOARD = "1854451025"
const val DAYS = 14L
/** Put in front by the calendar sync: scheduled in Outlook but on neither monday board, so only a placeholder. */
const val SKULL = "☠️"

/** One install or ship job. start is null for a hot job that has no date. Same rules as the web calendar (index.html). */
data class Entry(val itemId: String, val name: String, val start: LocalDate?, val end: LocalDate?,
                 val region: String, val color: String, val hot: Boolean, val ship: Boolean, val who: String)

sealed class Row {
    data class Day(val text: String) : Row()
    data class Job(val itemId: String, val name: String, val sub: String, val color: Int, val raw: String) : Row()
}

class ApiError(msg: String) : Exception(msg)

/** Settings, the encrypted token, and the last good copy of the data. */
object Store {
    private const val KEY = "asi_token"
    fun prefs(c: Context) = c.getSharedPreferences("asi", Context.MODE_PRIVATE)
    private fun file(c: Context) = File(c.filesDir, "entries.json")

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun setToken(c: Context, token: String) {
        val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = ci.iv + ci.doFinal(token.toByteArray())
        prefs(c).edit().putString("token", Base64.encodeToString(out, Base64.NO_WRAP)).putBoolean("sample", false).apply()
    }
    fun token(c: Context): String? = try {
        prefs(c).getString("token", null)?.let {
            val b = Base64.decode(it, Base64.NO_WRAP)
            val ci = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
            String(ci.doFinal(b, 12, b.size - 12))
        }
    } catch (e: Exception) { null }

    fun sample(c: Context) = prefs(c).getBoolean("sample", false)
    fun ready(c: Context) = sample(c) || prefs(c).contains("token")
    fun signOut(c: Context) {
        prefs(c).edit().remove("token").remove("sample").remove("status").remove("ok").apply(); file(c).delete()
    }
    fun status(c: Context): String = prefs(c).getString("status", "") ?: ""

    @Synchronized fun save(c: Context, list: List<Entry>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("i", it.itemId).put("n", it.name).put("s", it.start?.toString() ?: "").put("e", it.end?.toString() ?: "")
            .put("r", it.region).put("c", it.color).put("h", it.hot).put("p", it.ship).put("w", it.who)) }
        val tmp = File(c.filesDir, "entries.tmp"); tmp.writeText(a.toString()); tmp.renameTo(file(c))
    }
    @Synchronized fun load(c: Context): List<Entry> = try {
        val a = JSONArray(file(c).readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("i"), it.getString("n"), day(it.getString("s")), day(it.getString("e")),
            it.getString("r"), it.getString("c"), it.getBoolean("h"), it.getBoolean("p"), it.getString("w")) }
    } catch (e: Exception) { emptyList() }

    /** Reads everything again. On any failure the last good copy stays on screen, with the reason in the status line. */
    @Synchronized fun refresh(c: Context) {
        val time = LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        val today = LocalDate.now().format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        val status = try {
            val list = if (sample(c)) Monday.build(Sample.wip(), Sample.installs(), Sample.colors())
                else Monday.fetch(token(c) ?: throw ApiError("Enter your monday token again"))
            save(c, list)
            prefs(c).edit().putString("ok", "$today, $time").apply()
            (if (sample(c)) "SAMPLE JOBS · " else "") + "Updated $today, $time"
        } catch (e: Exception) {
            val why = (e as? ApiError)?.message ?: "Can't reach monday"
            why + (prefs(c).getString("ok", null)?.let { " · showing $it" } ?: "")
        }
        prefs(c).edit().putString("status", status).apply()
    }
}

fun day(s: String?): LocalDate? = try { if (s.isNullOrBlank()) null else LocalDate.parse(s.take(10)) } catch (e: Exception) { null }

/** Read-only monday calls. */
object Monday {
    private const val REGION = "status_14"; private const val HOT = "color_mmahhh1b"; private const val SHIP = "dropdown9"
    private const val TC = "date2"; private const val TCE = "date_mm7hbpfn"
    private const val S_JOB = "board_relation_mma1z975"; private const val S_DATES = "timerange_mma1kw36"
    private const val S_WHO = "multiple_person_mma15gj2"; private const val S_REGION = "text_mma1waty"
    private const val WIP_F = "id name column_values(ids:[\"$REGION\",\"$HOT\",\"$SHIP\",\"$TC\",\"$TCE\"]){ id text ... on StatusValue { label_style { color } } }"
    private const val INST_F = "id name column_values(ids:[\"$S_JOB\",\"$S_DATES\",\"$S_WHO\",\"$S_REGION\"]){ id text ... on BoardRelationValue { linked_item_ids } ... on TimelineValue { from to } }"

    internal fun api(token: String, query: String): JSONObject {
        val con = URL("https://api.monday.com/v2").openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"; con.connectTimeout = 20000; con.readTimeout = 45000; con.doOutput = true
            con.instanceFollowRedirects = false
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("Authorization", token)
            con.outputStream.use { it.write(JSONObject().put("query", query).toString().toByteArray()) }
            val code = con.responseCode
            if (code == 401 || code == 403) throw ApiError("monday didn't accept the token")
            if (code == 429) throw ApiError("monday is busy, will retry")
            if (code != 200) throw ApiError("monday error $code")
            val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            if (j.has("errors") || !j.has("data")) throw ApiError("monday returned an error")
            return j.getJSONObject("data")
        } finally { con.disconnect() }
    }
    private fun board(token: String, id: String, fields: String): List<JSONObject> {
        val boards = api(token, "query{ boards(ids:[$id]){ items_page(limit:500){ cursor items{ $fields } } } }").getJSONArray("boards")
        if (boards.length() == 0) throw ApiError("Your monday account can't open the ${if (id == WIP_BOARD) "WIP" else "Test Calendar"} board")
        var page = boards.getJSONObject(0).getJSONObject("items_page")
        val out = ArrayList(page.getJSONArray("items").list())
        while (!page.isNull("cursor")) {
            page = api(token, "query{ next_items_page(limit:500, cursor:${JSONObject.quote(page.getString("cursor"))}){ cursor items{ $fields } } }").getJSONObject("next_items_page")
            out += page.getJSONArray("items").list()
        }
        return out
    }
    private fun regionColors(token: String): Map<String, String> = try {
        val s = api(token, "query{ boards(ids:[$WIP_BOARD]){ columns(ids:[\"$REGION\"]){ settings } } }")
            .getJSONArray("boards").getJSONObject(0).getJSONArray("columns").getJSONObject(0).get("settings")
        val o = if (s is JSONObject) s else JSONObject(s.toString())
        o.getJSONArray("labels").list().associate { it.optString("label") to it.optString("hex") }
    } catch (e: Exception) { emptyMap() }   // colors only: jobs still load without them

    fun fetch(token: String) = build(board(token, WIP_BOARD, WIP_F), board(token, INSTALL_BOARD, INST_F), regionColors(token))

    internal fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k).trim()

    fun build(wip: List<JSONObject>, installs: List<JSONObject>, colors: Map<String, String>): List<Entry> {
        class J(val name: String, val region: String, val color: String, val hot: Boolean)
        val jobs = HashMap<String, J>(); val out = ArrayList<Entry>()
        for (it in wip) {
            val cv = it.getJSONArray("column_values").list().associateBy { c -> c.getString("id") }
            val id = it.getString("id"); val name = it.getString("name")
            val j = J(name, cv[REGION]?.str("text") ?: "", cv[REGION]?.optJSONObject("label_style")?.str("color") ?: "", !cv[HOT]?.str("text").isNullOrEmpty())
            jobs[id] = j
            val label = cv[SHIP]?.str("text") ?: ""
            val labels = label.lowercase().split(",").map { l -> l.trim() }
            val tc = day(cv[TC]?.str("text")); val tce = day(cv[TCE]?.str("text"))
            if (tc != null && "install project" !in labels && "shipped" !in labels && "done" !in labels)
                out += Entry(id, name, tc, if (tce != null && tce >= tc) tce else tc, label.ifEmpty { "Ship/Install not set" }, "#7f5347", j.hot, true, "")
        }
        for (r in installs) {
            val cv = r.getJSONArray("column_values").list().associateBy { c -> c.getString("id") }
            val s = day(cv[S_DATES]?.str("from")) ?: continue
            val e = day(cv[S_DATES]?.str("to")) ?: s
            val id = cv[S_JOB]?.optJSONArray("linked_item_ids")?.let { a -> if (a.length() > 0) a.get(0).toString() else "" } ?: ""
            val j = jobs[id]
            var region = j?.region ?: ""; var color = j?.color ?: ""; var ship = false
            if (region.isEmpty() || region.lowercase() == "pm/ sales please select") {
                region = cv[S_REGION]?.str("text") ?: ""
                if (region == "__SHIP__") { region = "Ship"; color = "#7f5347"; ship = true } else color = colors[region] ?: ""
            }
            val who = (cv[S_WHO]?.str("text") ?: "").split(",").map { n -> n.trim().split(Regex("\\s+")).filter { p -> p.isNotEmpty() } }
                .filter { p -> p.isNotEmpty() }.joinToString(" ") { p -> (p.first().take(1) + if (p.size > 1) p.last().take(1) else "").uppercase() }
            out += Entry(id, j?.name ?: r.getString("name"), s, if (e < s) s else e, region, color, j?.hot ?: false, ship, who)
        }
        // hot jobs with no date anywhere still need to be seen
        val dated = out.map { it.itemId }.toSet()
        jobs.filter { it.value.hot && it.key !in dated }.forEach { (id, j) -> out += Entry(id, j.name, null, null, j.region, j.color, true, false, "") }
        return out
    }
}

fun JSONArray.list(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** What the widget and the app list show: each day of the next 2 weeks, hot jobs first. */
object Rows {
    private val D = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
    private val SHORT = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    /** Jobs that have dates, after the Ship jobs / Hot only filters. */
    fun shown(c: Context): List<Entry> {
        val p = Store.prefs(c); val showShip = p.getBoolean("ship", true); val hotOnly = p.getBoolean("hotOnly", false)
        return Store.load(c).filter { it.start != null && it.end != null && (showShip || !it.ship) && (!hotOnly || it.hot) }
    }
    val order: Comparator<Entry> = compareByDescending<Entry> { it.hot }.thenBy { it.ship }.thenBy { it.name }
    fun on(list: List<Entry>, d: LocalDate) = list.filter { it.start!! <= d && it.end!! >= d }.sortedWith(order)
    /** Mon-Fri, plus the weekend when a job starts or ends on one. */
    fun weekend(list: List<Entry>, from: LocalDate, to: LocalDate) =
        list.any { e -> listOf(e.start!!, e.end!!).any { it in from..to && it.dayOfWeek.value > 5 } }

    /** One week, days stacked top to bottom, every job listed on each day it runs. */
    fun week(c: Context, monday: LocalDate, today: LocalDate = LocalDate.now()): List<Row> {
        val all = shown(c); val rows = ArrayList<Row>()
        for (i in 0L until (if (weekend(all, monday, monday.plusDays(6))) 7L else 5L)) {
            val d = monday.plusDays(i); val jobs = on(all, d)
            rows += Row.Day((if (d == today) "Today · " else "") + d.format(D) + if (jobs.isEmpty()) " · nothing scheduled" else "")
            jobs.forEach { e -> val n = ChronoUnit.DAYS.between(e.start, e.end) + 1
                rows += job(e, if (n > 1) "day ${ChronoUnit.DAYS.between(e.start, d) + 1} of $n" else "") }
        }
        return rows
    }
    fun of(c: Context, today: LocalDate = LocalDate.now()): List<Row> {
        val all = Store.load(c); val last = today.plusDays(DAYS - 1)
        val near = shown(c).filter { it.end!! >= today && it.start!! <= last }
        val rows = ArrayList<Row>()
        val on = near.map { it.itemId }.toSet()
        val far = all.filter { it.hot && it.itemId !in on }.groupBy { it.itemId }.values.map { g ->
            val s = g.sortedBy { it.start ?: LocalDate.MAX }; s.firstOrNull { it.end != null && it.end >= today } ?: s.last() }
        if (far.isNotEmpty()) {
            rows += Row.Day("🔥 Hot, not listed below")
            far.sortedBy { it.start ?: LocalDate.MAX }.forEach { e ->
                rows += job(e, e.start?.let { (if (e.ship) "ships " else "install ") + it.format(SHORT) } ?: "no date") }
        }
        near.groupBy { maxOf(it.start!!, today) }.toSortedMap().forEach { (d, list) ->
            rows += Row.Day((if (d == today) "Today · " else if (d == today.plusDays(1)) "Tomorrow · " else "") + d.format(D))
            list.sortedWith(order).forEach { e ->
                rows += job(e, if (e.end!! > d) "thru " + e.end.format(D) else "") }
        }
        return rows
    }
    private fun job(e: Entry, extra: String) = Row.Job(e.itemId, (if (e.hot) "🔥 " else "") + (if (e.ship) "🚚 " else "") + e.name,
        listOf(e.region, extra, e.who).filter { it.isNotEmpty() }.joinToString(" · "),
        try { Color.parseColor(e.color) } catch (x: Exception) { Color.parseColor("#9aa0b4") }, e.name)
}

/** Made-up jobs in monday's own response format, so sample mode exercises the same code as live data. */
object Sample {
    private fun d(n: Long) = LocalDate.now().plusDays(n).toString()
    private fun cv(id: String, text: String?) = JSONObject().put("id", id).put("text", text ?: JSONObject.NULL)
    fun colors() = mapOf("Lafayette" to "#00c875", "Texas" to "#579bfc")
    private fun w(id: Int, name: String, region: String, color: String, hot: Boolean, ship: String, tc: String?) =
        JSONObject().put("id", "$id").put("name", name).put("column_values", JSONArray()
            .put(cv("status_14", region.ifEmpty { null }).put("label_style", if (color.isEmpty()) JSONObject.NULL else JSONObject().put("color", color)))
            .put(cv("color_mmahhh1b", if (hot) "HOT" else null)).put(cv("dropdown9", ship)).put(cv("date2", tc)).put(cv("date_mm7hbpfn", null)))
    fun wip() = listOf(
        w(1, "10001 Sample Bank - Monument", "Baton Rouge", "#df2f4a", true, "Install Project", d(1)),
        w(2, "10002 Sample Clinic - Interior signs", "NOLA", "#007eb5", false, "Install Project", d(0)),
        w(3, "10003 Sample School - Letters", "", "", false, "Install Project", d(3)),
        w(4, "10004 Sample Marina - Banners", "Texas", "#579bfc", true, "Ship Project", d(0)),
        w(5, "10005 Sample Office - Directory", "NOLA", "#007eb5", false, "Client Pick Up", d(2)),
        w(6, "10006 Sample Plant - Safety signs", "Houma", "#fdab3d", true, "Install Project", null),
        w(7, "10007 Already shipped (should not show)", "Houma", "#fdab3d", false, "Shipped", d(1)))
    private fun i(id: Int, job: Int, from: String, to: String, who: String, region: String) =
        JSONObject().put("id", "$id").put("name", "x").put("column_values", JSONArray()
            .put(cv("board_relation_mma1z975", null).put("linked_item_ids", JSONArray().put("$job")))
            .put(cv("timerange_mma1kw36", "$from - $to").put("from", from).put("to", to))
            .put(cv("multiple_person_mma15gj2", who)).put(cv("text_mma1waty", region)))
    fun installs() = listOf(i(91, 1, d(1), d(3), "Pat Sample, Lee Test", "Baton Rouge"), i(92, 2, d(-1), d(1), "Sam Sample", "NOLA"),
        i(93, 3, d(4), d(4), "", "Lafayette"), placeholder(94, "$SKULL 10008 Sample Church - Plaques", d(0), "Texas"), placeholder(95, "$SKULL Sample Ballpark Graphics", d(2), "NOLA"))
    private fun placeholder(id: Int, name: String, on: String, region: String) = i(id, 0, on, on, "", region).put("name", name)
        .apply { getJSONArray("column_values").getJSONObject(0).put("linked_item_ids", JSONArray()) }
}
