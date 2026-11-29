package md.utm.digitalmirror.desktop.tracking

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import md.utm.digitalmirror.domain.WindowMatch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Jurnalul zilei pe calculator: la fiecare 5 secunde, ce program e în față și dacă stai la el.
 * Momentele la fel, unul după altul, se unesc într-o „bucată” (de la, până la, program, titlu, fel).
 * Totul rămâne în %USERPROFILE%\.digitalmirror\<cont>\tracking\<zi>.json; la server ajung doar minutele
 * pe care le adaugi la o activitate.
 */
class WorkTracker(private val dir: File, private val scope: CoroutineScope) {

    data class Piece(
        val start: Long,
        val end: Long,
        val exe: String,
        val title: String,
        val kind: WindowMatch.Kind,
        val activityUid: String? = null          // după ce ai adăugat timpul la o activitate
    ) {
        val minutes: Int get() = ((end - start) / 60_000).toInt()
        val seconds: Long get() = (end - start) / 1000
    }

    companion object {
        const val STEP_MILLIS = 5_000L
        /** Fără tastatură și mouse atâta timp: ești în pauză, nu la lucru. */
        const val IDLE_AFTER_MILLIS = 5 * 60_000L
        /** O pauză mai scurtă de atât între două momente la fel nu rupe bucata. */
        private const val JOIN_GAP_MILLIS = 15_000L
    }

    /** Crește la fiecare schimbare, ca ecranul să se redeseneze. */
    var version by mutableIntStateOf(0)
        private set
    var current by mutableStateOf<ActiveWindow.Sample?>(null)
        private set
    var enabled by mutableStateOf(true)

    private var day: LocalDate = LocalDate.now()
    private val pieces = mutableListOf<Piece>()
    private var job: Job? = null

    init { load(day) }

    @Synchronized
    fun today(): List<Piece> = pieces.toList()

    fun start() {
        if (job != null || !ActiveWindow.isSupported) return
        job = scope.launch {
            var lastSave = 0L
            while (isActive) {
                if (enabled) {
                    val sample = withContext(Dispatchers.IO) { ActiveWindow.read() }
                    current = sample
                    if (sample != null) record(sample, System.currentTimeMillis())
                    if (System.currentTimeMillis() - lastSave > 60_000) {
                        withContext(Dispatchers.IO) { save() }
                        lastSave = System.currentTimeMillis()
                    }
                }
                delay(STEP_MILLIS)
            }
        }
    }

    @Synchronized
    private fun record(sample: ActiveWindow.Sample, now: Long) {
        val today = LocalDate.now()
        if (today != day) {           // a trecut miezul nopții: ziua nouă începe curat
            save()
            day = today
            pieces.clear()
            load(today)
        }
        val kind = if (sample.idleMillis >= IDLE_AFTER_MILLIS) WindowMatch.Kind.IDLE else WindowMatch.kind(sample.exe, sample.title)
        val title = if (kind == WindowMatch.Kind.IDLE) "" else WindowMatch.cleanTitle(sample.title)
        val exe = if (kind == WindowMatch.Kind.IDLE) "" else sample.exe
        val last = pieces.lastOrNull()
        if (last != null && last.exe == exe && last.title == title && last.kind == kind && now - last.end <= JOIN_GAP_MILLIS) {
            pieces[pieces.size - 1] = last.copy(end = now)
        } else {
            pieces += Piece(now, now + STEP_MILLIS, exe, title, kind)
        }
        version++
    }

    /** Bucățile [indices] au fost adăugate la activitatea [activityUid]: nu se mai propun. */
    @Synchronized
    fun markAttributed(keys: Set<Long>, activityUid: String) {
        for (i in pieces.indices) if (pieces[i].start in keys) pieces[i] = pieces[i].copy(activityUid = activityUid)
        save()
        version++
    }

    @Synchronized
    fun save() {
        val file = File(dir, "$day.json")
        file.parentFile.mkdirs()
        val list = JSONArray()
        pieces.forEach { p ->
            list.put(
                JSONObject().put("start", p.start).put("end", p.end).put("exe", p.exe).put("title", p.title)
                    .put("kind", p.kind.name).put("activityUid", p.activityUid ?: JSONObject.NULL)
            )
        }
        file.writeText(list.toString())
    }

    @Synchronized
    private fun load(date: LocalDate) {
        val file = File(dir, "$date.json")
        if (!file.exists()) return
        runCatching {
            val list = JSONArray(file.readText())
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                pieces += Piece(
                    o.getLong("start"), o.getLong("end"), o.getString("exe"), o.getString("title"),
                    WindowMatch.Kind.valueOf(o.getString("kind")),
                    o.optString("activityUid").takeIf { it.isNotBlank() && !o.isNull("activityUid") }
                )
            }
        }
    }

    /** Ce ai făcut azi, pe programe: lucru, distrageri și pauze, cu titlurile cele mai lungi. */
    data class AppTotal(val exe: String, val seconds: Long, val kind: WindowMatch.Kind, val topTitles: List<Pair<String, Long>>)

    fun totalsByApp(): List<AppTotal> = today().filter { it.kind != WindowMatch.Kind.IDLE }
        .groupBy { it.exe to it.kind }
        .map { (key, list) ->
            AppTotal(
                key.first, list.sumOf { it.seconds }, key.second,
                list.groupBy { it.title }.map { (t, ps) -> t to ps.sumOf { it.seconds } }.sortedByDescending { it.second }.take(3)
            )
        }
        .sortedByDescending { it.seconds }

    fun secondsOf(kind: WindowMatch.Kind): Long = today().filter { it.kind == kind }.sumOf { it.seconds }

    /** Distragerile dintr-un interval (pentru „90 min, din care 12 min distrageri”). */
    fun distractionSeconds(from: Long, to: Long): Long = today().filter { it.kind == WindowMatch.Kind.DISTRACTION }
        .sumOf { (minOf(it.end, to) - maxOf(it.start, from)).coerceAtLeast(0) } / 1000

    /**
     * De când nu mai lucrezi (pauză sau distrageri, fără întrerupere până acum); null dacă lucrezi.
     * Pentru întrebarea „Pauză sau lucrai la altceva?” cât merge cronometrul.
     */
    fun awaySince(): Long? {
        val list = today()
        var since: Long? = null
        for (p in list.asReversed()) {
            if (p.kind == WindowMatch.Kind.WORK) break
            since = p.start
        }
        return since
    }

    /** O propunere: timp lucrat într-un program care seamănă cu o activitate de azi. */
    data class Suggestion(val activityUid: String, val seconds: Long, val pieceKeys: Set<Long>, val example: String)

    /**
     * Bucățile de lucru încă neadăugate, potrivite cu activitățile deschise de azi după titlu;
     * fără ce a măsurat deja cronometrul ([measured] = intervalele sesiunilor). Doar de la 5 minute în sus.
     */
    fun suggestions(activities: Map<String, String>, measured: List<Pair<Long, Long>>): List<Suggestion> =
        today().filter { p ->
            p.kind == WindowMatch.Kind.WORK && p.activityUid == null &&
                    measured.none { (s, e) -> p.start < e && s < p.end }
        }.mapNotNull { p -> WindowMatch.bestActivity(p.exe, p.title, activities)?.let { it to p } }
            .groupBy({ it.first }, { it.second })
            .map { (uid, list) ->
                val top = list.maxBy { it.seconds }
                Suggestion(uid, list.sumOf { it.seconds }, list.map { it.start }.toSet(), "${WindowMatch.appName(top.exe)} · ${top.title}")
            }
            .filter { it.seconds >= 5 * 60 }
            .sortedByDescending { it.seconds }

    fun timeOf(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime().withNano(0).toString().take(5)
}
