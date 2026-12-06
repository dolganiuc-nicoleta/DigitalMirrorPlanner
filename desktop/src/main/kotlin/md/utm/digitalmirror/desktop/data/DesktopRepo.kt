package md.utm.digitalmirror.desktop.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import md.utm.digitalmirror.domain.Availability
import md.utm.digitalmirror.domain.CategoryGuess
import md.utm.digitalmirror.domain.DayLoad
import md.utm.digitalmirror.domain.QuickCapture
import md.utm.digitalmirror.domain.SleepPlanner
import md.utm.digitalmirror.domain.TitleKey
import md.utm.digitalmirror.domain.WeekBoard
import md.utm.digitalmirror.domain.WeekPlanner
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/**
 * Datele contului pe calculator, ca activități, categorii și sesiuni de cronometru, peste rândurile sincronizate.
 * Fiecare schimbare se scrie local imediat și pleacă la server câteva secunde mai târziu;
 * ce se schimbă pe telefon vine la fiecare minut (și la cerere).
 */
class DesktopRepo(private val api: ServerApi, uid: String, private val scope: CoroutineScope) {

    data class Act(
        val uid: String,
        val title: String,
        val categoryUid: String?,
        val date: LocalDate,
        val start: Int?,
        val plannedMinutes: Int,
        val actualMinutes: Int?,
        val state: String,
        val data: JSONObject
    ) {
        /** Cât ocupă în zi: durata reală dacă e făcută, altfel cea planificată. */
        val minutes: Int get() = actualMinutes?.takeIf { state == "DONE" || state == "PARTIAL" } ?: plannedMinutes
        val open: Boolean get() = state == "PLANNED" || state == "IN_PROGRESS"
    }

    data class Cat(val uid: String, val name: String, val colorHex: String, val icon: String?)
    data class Session(val uid: String, val activityUid: String, val startedAt: Long, val endedAt: Long?)

    /** O zi pe tablă: activitățile, blocurile fixe și cât încape realist. */
    data class Day(val date: LocalDate, val activities: List<Act>, val fixed: List<Availability.Block>, val capacity: Int, val dayOff: Boolean) {
        val plannedMinutes: Int get() = activities.sumOf { it.minutes }
        val fixedMinutes: Int get() = WeekBoard.fixedMinutes(fixed.map { it.start to it.end })
        val load: WeekBoard.Load get() = WeekBoard.load(plannedMinutes, capacity)
    }

    private val store = LocalStore(File(AppDirs.forUser(uid), "store.json"))

    /** Crește la fiecare schimbare, ca ecranele să se redeseneze. */
    var version by mutableIntStateOf(0)
        private set
    var syncStatus by mutableStateOf("Nesincronizat încă")
        private set
    var syncing by mutableStateOf(false)
        private set

    private fun changed() {
        version++
        scheduleSync()
    }

    // ---- citire ----

    fun categories(): List<Cat> = store.all("category").map { r ->
        val d = r.data!!
        Cat(r.uid, d.optString("name"), d.optString("colorHex", "#378ADD"), d.optString("icon").takeIf { it.isNotBlank() && !d.isNull("icon") })
    }

    fun activities(): List<Act> = store.all("activity").mapNotNull { r -> toAct(r.uid, r.data ?: return@mapNotNull null) }

    private fun toAct(uid: String, d: JSONObject): Act? {
        val date = runCatching { LocalDate.parse(d.optString("date")) }.getOrNull() ?: return null
        fun int(key: String) = if (d.has(key) && !d.isNull(key)) d.getInt(key) else null
        return Act(
            uid = uid,
            title = d.optString("title"),
            categoryUid = d.optString("categoryUid").takeIf { it.isNotBlank() && !d.isNull("categoryUid") },
            date = date,
            start = int("plannedStartMinute"),
            plannedMinutes = int("userEstimatedMinutes") ?: int("estimatedMinutes") ?: 30,
            actualMinutes = int("actualMinutes"),
            state = d.optString("state", "PLANNED"),
            data = d
        )
    }

    fun sessions(): List<Session> = store.all("work_session").mapNotNull { r ->
        val d = r.data ?: return@mapNotNull null
        Session(r.uid, d.optString("activityUid"), d.getLong("startedAt"), if (d.isNull("endedAt")) null else d.getLong("endedAt"))
    }

    fun running(): Session? = sessions().firstOrNull { it.endedAt == null }

    private fun rules(): List<Availability.Rule> = store.all("availability_rule").mapIndexed { i, r ->
        val d = r.data!!
        Availability.Rule(
            i.toLong() + 1, d.optString("title"), d.optInt("daysMask"), d.optInt("startMinute"), d.optInt("endMinute"),
            d.optInt("travelBeforeMinutes"), d.optInt("travelAfterMinutes"), null
        )
    }

    private fun daysOff(): Set<String> = store.all("day_off").mapNotNull { it.data?.optString("date") }.toSet()

    /** Zilele pentru tablă, cu încărcarea: cât reușești de obicei (din istoric) și cât lasă liber lucrurile fixe. */
    fun days(dates: List<LocalDate>): List<Day> {
        val all = activities().filter { it.state != "POSTPONED" && it.state != "ABANDONED" }
        val rules = rules()
        val off = daysOff()
        val today = LocalDate.now()
        val history = all.filter { (it.state == "DONE" || it.state == "PARTIAL") && it.date.isBefore(today) }
            .groupBy { it.date }.map { (date, list) -> DayLoad.DayTotal(date, list.sumOf { it.actualMinutes ?: it.plannedMinutes }) }
        val (wake, bed) = SleepPlanner.activeWindow(emptyList())
        return dates.map { date ->
            val dayOff = date.toString() in off
            val fixed = Availability.blocksFor(date, rules, off)
            val typical = DayLoad.compute(0, history, date).typicalMinutes
            val budget = WeekPlanner.DayInput(date, emptyList(), typicalMinutes = typical).budget
            Day(
                date = date,
                activities = all.filter { it.date == date }.sortedWith(compareBy({ it.start ?: Int.MAX_VALUE }, { it.title })),
                fixed = fixed,
                capacity = if (dayOff) 0 else WeekBoard.capacity(budget, bed - wake, WeekBoard.fixedMinutes(fixed.map { it.start to it.end })),
                dayOff = dayOff
            )
        }
    }

    // ---- schimbări ----

    /**
     * Ce scrii într-o zi („licență 2h, sală 1h la 18”): una sau mai multe activități în ziua aceea.
     * [atMinute] = ora la care ai dat clic în orar (dacă textul nu spune alta). Întoarce UUID-ul primei activități.
     */
    fun add(date: LocalDate, text: String, atMinute: Int? = null): String? {
        val items = QuickCapture.parse(text, date).filter { it.title.isNotBlank() }
            .map { if (it.startMinute == null && atMinute != null) it.copy(startMinute = atMinute) else it }
        if (items.isEmpty()) return null
        var first: String? = null
        val cats = categories()
        val known = activities().mapNotNull { a ->
            a.categoryUid?.let { cu -> cats.indexOfFirst { it.uid == cu }.takeIf { it >= 0 } }
                ?.let { CategoryGuess.Known(TitleKey.of(a.title), it.toLong()) }
        }
        for (item in items) {
            val catIndex = CategoryGuess.guess(item.title, cats.mapIndexed { i, c -> CategoryGuess.Cat(i.toLong(), c.name) }, known)
            val minutes = item.minutes ?: 60
            val data = JSONObject()
                .put("title", item.title.trim())
                .put("categoryUid", catIndex?.let { cats[it.toInt()].uid } ?: JSONObject.NULL)
                .put("date", (item.date ?: date).toString())   // „mâine”, „joi” din text au întâietate
                .put("plannedStartMinute", item.startMinute ?: JSONObject.NULL)
                .put("userGuessMinutes", item.minutes ?: JSONObject.NULL)
                .put("estimatedMinutes", JSONObject.NULL)
                .put("estimatedLowMinutes", JSONObject.NULL)
                .put("estimatedHighMinutes", JSONObject.NULL)
                .put("userEstimatedMinutes", minutes)
                .put("actualMinutes", JSONObject.NULL)
                .put("actualSource", JSONObject.NULL)
                .put("state", "PLANNED")
                .put("note", "")
                .put("createdAt", System.currentTimeMillis())
                .put("postponedCount", 0)
                .put("titleKey", TitleKey.of(item.title))
                .put("tags", "")
                .put("weekTaskUid", JSONObject.NULL)
                .put("placeId", JSONObject.NULL)
                .put("prepStepId", JSONObject.NULL)
            val uid = UUID.randomUUID().toString().replace("-", "")
            if (first == null) first = uid
            store.put("activity", uid, data)
        }
        changed()
        return first
    }

    private fun update(act: Act, change: JSONObject.() -> Unit) {
        val d = JSONObject(act.data.toString()).apply(change)
        store.put("activity", act.uid, d)
        changed()
    }

    fun move(uid: String, date: LocalDate) {
        val a = activities().firstOrNull { it.uid == uid } ?: return
        if (a.date == date) return
        update(a) {
            put("date", date.toString())
            // mutată după ce i-a venit ziua: e o amânare (ca pe telefon)
            if (!a.date.isAfter(LocalDate.now()) && date.isAfter(a.date)) put("postponedCount", optInt("postponedCount") + 1)
        }
    }

    fun cancel(uid: String) {
        stopIfRunning(uid)
        activities().firstOrNull { it.uid == uid }?.let { a -> update(a) { put("state", "ABANDONED") } }
    }

    // ---- cronometrul ----

    fun startTimer(uid: String) {
        running()?.let { stopTimer() }
        val a = activities().firstOrNull { it.uid == uid } ?: return
        store.put(
            "work_session", UUID.randomUUID().toString().replace("-", ""),
            JSONObject().put("activityUid", uid).put("startedAt", System.currentTimeMillis()).put("endedAt", JSONObject.NULL)
        )
        update(a) { put("state", "IN_PROGRESS") }
    }

    /** Oprește cronometrul; durata reală a activității devine suma sesiunilor ei. */
    fun stopTimer() {
        val s = running() ?: return
        store.put("work_session", s.uid, JSONObject().put("activityUid", s.activityUid).put("startedAt", s.startedAt).put("endedAt", System.currentTimeMillis()))
        val a = activities().firstOrNull { it.uid == s.activityUid } ?: return changed()
        update(a) { put("actualMinutes", trackedMinutes(a.uid)) }
    }

    private fun stopIfRunning(uid: String) {
        if (running()?.activityUid == uid) stopTimer()
    }

    fun trackedMinutes(uid: String): Int {
        val now = System.currentTimeMillis()
        val ms = sessions().filter { it.activityUid == uid }.sumOf { (it.endedAt ?: now) - it.startedAt }
        return ((ms + 30_000) / 60_000).toInt()
    }

    /** „Gata”: durata reală vine din cronometru; fără sesiuni, se socotește cea planificată. */
    fun finish(uid: String) {
        stopIfRunning(uid)
        val a = activities().firstOrNull { it.uid == uid } ?: return
        val tracked = trackedMinutes(uid)
        update(a) {
            put("state", "DONE")
            put("actualMinutes", if (tracked > 0) tracked else a.plannedMinutes)
            put("actualSource", if (tracked > 0) "TIMER" else "AS_PLANNED")
        }
    }

    // ---- editarea unei activități (panoul de detalii) ----

    fun act(uid: String): Act? = activities().firstOrNull { it.uid == uid }

    private fun edit(uid: String, change: JSONObject.() -> Unit) { act(uid)?.let { update(it, change) } }

    fun setTitle(uid: String, title: String) {
        if (title.isBlank()) return
        edit(uid) { put("title", title.trim()); put("titleKey", TitleKey.of(title)) }
    }

    fun setCategory(uid: String, categoryUid: String?) = edit(uid) { put("categoryUid", categoryUid ?: JSONObject.NULL) }

    /** Ora de început (minute de la miezul nopții) sau null = „fără oră”. */
    fun setStart(uid: String, minute: Int?) = edit(uid) { put("plannedStartMinute", minute?.coerceIn(0, 24 * 60 - 5) ?: JSONObject.NULL) }

    fun setPlanned(uid: String, minutes: Int) = edit(uid) { put("userEstimatedMinutes", minutes.coerceIn(5, 16 * 60)) }

    fun setNote(uid: String, note: String) = edit(uid) { put("note", note) }

    /** Ștergerea (cu sesiunile ei); ajunge ca ștergere și pe telefon. */
    fun delete(uid: String) {
        stopIfRunning(uid)
        sessions().filter { it.activityUid == uid }.forEach { store.delete("work_session", it.uid) }
        store.delete("activity", uid)
        changed()
    }

    /** O activitate terminată redevine de făcut (de ex. bifată din greșeală). */
    fun reopen(uid: String) = edit(uid) { put("state", if (trackedMinutes(uid) > 0) "IN_PROGRESS" else "PLANNED") }

    fun sessionsOf(uid: String): List<Session> = sessions().filter { it.activityUid == uid }.sortedBy { it.startedAt }

    /**
     * Cât durează de obicei, din istoric (aceeași logică ca pe telefon): activitățile terminate cu durată sigură
     * (cronometru, corectată de tine, locație, calculator), cele recente cântărind mai mult.
     */
    fun estimate(a: Act): md.utm.digitalmirror.domain.HistoryEstimator.Estimate {
        val cats = categories().map { it.uid }
        fun catId(uid: String?) = uid?.let { cats.indexOf(it) }?.takeIf { it >= 0 }?.toLong()
        val today = LocalDate.now()
        val reliable = setOf("TIMER", "MANUAL", "LOCATION", "COMPUTER")
        val history = activities()
            .filter { it.uid != a.uid && (it.state == "DONE" || it.state == "PARTIAL") && (it.actualMinutes ?: 0) > 0 }
            .filter { it.data.isNull("actualSource") || it.data.optString("actualSource") in reliable }
            .map {
                md.utm.digitalmirror.domain.HistoryEstimator.Sample(
                    titleKey = it.data.optString("titleKey").ifBlank { TitleKey.of(it.title) },
                    categoryId = catId(it.categoryUid),
                    baseMinutes = it.data.optInt("userGuessMinutes").takeIf { m -> m > 0 } ?: it.plannedMinutes,
                    actualMinutes = it.actualMinutes!!,
                    ageDays = java.time.temporal.ChronoUnit.DAYS.between(it.date, today).toDouble().coerceAtLeast(0.0)
                )
            }
        val guess = a.data.optInt("userGuessMinutes").takeIf { it > 0 } ?: a.plannedMinutes
        return md.utm.digitalmirror.domain.HistoryEstimator.estimate(history, TitleKey.of(a.title), catId(a.categoryUid), guess)
    }

    /** Blocurile fixe (Cursuri…) dintr-o zi, pentru orar. */
    fun fixedBlocks(date: LocalDate): List<Availability.Block> = Availability.blocksFor(date, rules(), daysOff())

    // ---- închiderea zilei ----

    /** Ce s-a întâmplat cu o activitate: DONE, PARTIAL, POSTPONED (trece pe mâine) sau ABANDONED. */
    data class Closing(val uid: String, val state: String, val minutes: Int?, val source: String?)

    /** Propunerea pentru o activitate deschisă: durata din cronometru, din măsurarea calculatorului sau cea planificată. */
    fun closingProposal(a: Act): Closing {
        val tracked = trackedMinutes(a.uid)
        val measured = a.actualMinutes ?: 0
        return when {
            tracked > 0 && tracked >= measured -> Closing(a.uid, "DONE", tracked, "TIMER")
            measured > 0 -> Closing(a.uid, "DONE", measured, a.data.optString("actualSource").ifBlank { "COMPUTER" })
            else -> Closing(a.uid, "DONE", a.plannedMinutes, "AS_PLANNED")
        }
    }

    /** „Închide ziua”: aplică toate deciziile deodată (o singură sincronizare). Cele amânate trec pe ziua următoare. */
    fun closeDay(decisions: List<Closing>) {
        running()?.takeIf { r -> decisions.any { it.uid == r.activityUid } }?.let { stopTimer() }
        val byUid = activities().associateBy { it.uid }
        for (c in decisions) {
            val a = byUid[c.uid] ?: continue
            val d = JSONObject(a.data.toString())
            when (c.state) {
                "POSTPONED" -> {
                    d.put("date", a.date.plusDays(1).toString())
                    d.put("state", if ((a.actualMinutes ?: 0) > 0) "IN_PROGRESS" else "PLANNED")
                    d.put("postponedCount", d.optInt("postponedCount") + 1)
                }
                "ABANDONED" -> {
                    val tracked = trackedMinutes(a.uid)
                    d.put("state", "ABANDONED")
                    d.put("actualMinutes", if (tracked > 0) tracked else JSONObject.NULL)
                    d.put("actualSource", if (tracked > 0) "TIMER" else JSONObject.NULL)
                }
                else -> {
                    d.put("state", c.state)
                    d.put("actualMinutes", c.minutes ?: 0)
                    d.put("actualSource", c.source ?: JSONObject.NULL)
                }
            }
            store.put("activity", a.uid, d)
        }
        changed()
    }

    // ---- măsurarea automată ----

    /** Timpul măsurat pe calculator se adaugă la durata reală a activității (sursa: „COMPUTER”). */
    fun addMeasured(uid: String, minutes: Int) {
        if (minutes <= 0) return
        val a = activities().firstOrNull { it.uid == uid } ?: return
        update(a) {
            put("actualMinutes", (if (isNull("actualMinutes")) 0 else optInt("actualMinutes")) + minutes)
            put("actualSource", "COMPUTER")
            if (optString("state") == "PLANNED") put("state", "IN_PROGRESS")
        }
    }

    /** „A fost pauză”: cronometrul n-a mers între [from] și acum (sesiunea se taie, iar alta pornește acum). */
    fun excludeBreak(from: Long) {
        val s = running() ?: return
        if (from <= s.startedAt) return
        store.put("work_session", s.uid, JSONObject().put("activityUid", s.activityUid).put("startedAt", s.startedAt).put("endedAt", from))
        store.put(
            "work_session", UUID.randomUUID().toString().replace("-", ""),
            JSONObject().put("activityUid", s.activityUid).put("startedAt", System.currentTimeMillis()).put("endedAt", JSONObject.NULL)
        )
        changed()
    }

    // ---- sincronizarea ----

    private var pending: Job? = null

    /** Câteva secunde după o schimbare, ca mai multe schimbări rapide să plece împreună. */
    private fun scheduleSync() {
        pending?.cancel()
        pending = scope.launch {
            delay(3_000)
            syncNow()
        }
    }

    /** O cerere venită cât rula deja o sincronizare (de ex. un anunț de la server): mai rulăm o dată după ea. */
    private var again = false

    suspend fun syncNow() {
        if (!api.isConfigured) return
        if (syncing) { again = true; return }
        syncing = true
        try {
            do {
                again = false
                syncStatus = try {
                    val r = api.sync(store)
                    if (r.pulled > 0) version++
                    "Sincronizat la " + java.time.LocalTime.now().withNano(0).toString().take(5)
                } catch (e: Exception) {
                    e.message ?: "Sincronizarea nu a mers."
                }
            } while (again)
        } finally {
            syncing = false
        }
    }

    /** Sincronizarea de fundal: la pornire și apoi la fiecare minut (rezervă, dacă un anunț se pierde). */
    fun startAutoSync() {
        scope.launch {
            while (true) {
                syncNow()
                delay(60_000)
            }
        }
        startLive()
    }

    /** Adevărat cât legătura cu serverul e deschisă (schimbările de pe telefon vin în câteva secunde). */
    var live by mutableStateOf(false)
        private set

    /**
     * Legătura deschisă cu serverul: când telefonul trimite o schimbare, serverul ne anunță și ne sincronizăm imediat.
     * Cât nu stai la calculator (peste 10 minute fără tastatură și mouse), legătura se închide, ca serverul
     * din Azure să se poată opri (costă doar cât rulează); se redeschide când revii, cu o sincronizare.
     */
    private fun startLive() {
        scope.launch {
            var failures = 0
            while (true) {
                if (!api.isConfigured || userAway()) {
                    live = false
                    delay(15_000)
                    continue
                }
                val watcher = scope.launch {
                    // închidem legătura dacă pleci de la calculator
                    while (!userAway()) delay(30_000)
                }
                val listening = scope.launch {
                    try {
                        live = true
                        api.listen { scope.launch { syncNow() } }
                        failures = 0
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures++
                    } finally {
                        live = false
                    }
                }
                // oricare se termină primul: legătura închisă sau plecarea de la calculator
                kotlinx.coroutines.selects.select<Unit> {
                    watcher.onJoin {}
                    listening.onJoin {}
                }
                watcher.cancel()
                listening.cancel()
                listening.join()
                // după o reconectare putem fi rămas în urmă: sincronizăm o dată
                syncNow()
                delay((failures.coerceAtMost(6) * 10_000L).coerceAtLeast(1_000))
            }
        }
    }

    private fun userAway(): Boolean =
        md.utm.digitalmirror.desktop.tracking.ActiveWindow.isSupported &&
                md.utm.digitalmirror.desktop.tracking.ActiveWindow.idleMillis() > 10 * 60_000

    // ---- AI ----

    data class Move(val uid: String, val title: String, val from: LocalDate, val to: LocalDate, val reason: String)

    /** Aceleași date ca pe telefon: zilele de azi încolo (3 săptămâni), cu încărcarea și ce se poate muta. */
    suspend fun balance(firstDay: LocalDate, wish: String?): Pair<String, List<Move>> {
        val today = LocalDate.now()
        val dates = (0 until 21).map { firstDay.plusDays(it.toLong()) }.filter { !it.isBefore(today) }
        val days = days(dates)
        val body = JSONObject().put("days", org.json.JSONArray().apply {
            days.forEach { d ->
                put(
                    JSONObject().put("date", d.date.toString()).put("capacityMinutes", d.capacity)
                        .put("fixedMinutes", d.fixedMinutes).put("dayOff", d.dayOff)
                        .put("items", org.json.JSONArray().apply {
                            d.activities.forEach { a ->
                                put(JSONObject().put("id", a.uid).put("title", a.title).put("minutes", a.minutes).put("movable", a.state == "PLANNED"))
                            }
                        })
                )
            }
        }).put("wish", wish?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
        val r = api.balance(body)
        val byUid = days.flatMap { it.activities }.associateBy { it.uid }
        val moves = r.optJSONArray("moves") ?: org.json.JSONArray()
        return r.optString("summary") to (0 until moves.length()).mapNotNull { i ->
            val m = moves.getJSONObject(i)
            val a = byUid[m.optString("itemId")] ?: return@mapNotNull null
            val to = runCatching { LocalDate.parse(m.optString("toDate")) }.getOrNull() ?: return@mapNotNull null
            Move(a.uid, a.title, a.date, to, m.optString("reason"))
        }
    }
}
