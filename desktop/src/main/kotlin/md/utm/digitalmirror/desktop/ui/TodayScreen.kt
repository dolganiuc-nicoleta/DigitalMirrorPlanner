package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.desktop.tracking.WorkTracker
import md.utm.digitalmirror.domain.Availability
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

private val HOUR = 64.dp
private const val SNAP = 15

/** Ce se trage acum: activitatea, unde e mouse-ul (în fereastră), unde a fost apucată și cât e de mare. */
private class Drag(val act: DesktopRepo.Act, val grab: Offset, val size: IntSize) {
    var pointer by mutableStateOf(Offset.Zero)
}

/**
 * Azi, la calculator, ca într-o aplicație de calendar:
 *  - stânga: ce n-are oră (tragi pe orar ca să-i dai una) și ce a rămas din zilele trecute;
 *  - mijloc: orarul pe ore, cu lucrurile fixe (Cursuri), activitățile la orele lor și linia „acum”;
 *    un clic pe un loc gol adaugă o activitate la ora aceea;
 *  - dreapta: cronometrul și panoul de detalii al activității alese.
 */
@Composable
fun TodayScreen(repo: DesktopRepo, tracker: WorkTracker) {
    val today = LocalDate.now()
    var day by remember { mutableStateOf(today) }
    val version = repo.version
    val board = remember(version, day) { repo.days(listOf(day)).first() }
    val cats = remember(version) { repo.categories().associateBy { it.uid } }
    val running = remember(version) { repo.running() }
    val overdue = remember(version, day) { if (day == today) repo.activities().filter { it.open && it.date.isBefore(today) } else emptyList() }
    val openToClose = remember(version) { repo.activities().count { it.open && !it.date.isAfter(today) } }
    val primary = MaterialTheme.colorScheme.primary
    fun colorOf(a: DesktopRepo.Act) = hexColor(a.categoryUid?.let { cats[it]?.colorHex }, primary)

    // tragerea între listă și orar
    var drag by remember { mutableStateOf<Drag?>(null) }
    var root by remember { mutableStateOf(Rect.Zero) }
    var timelineView by remember { mutableStateOf(Rect.Zero) }     // partea vizibilă a orarului
    var timelineContent by remember { mutableStateOf(Rect.Zero) }  // tot orarul (se mișcă la derulare)
    var listArea by remember { mutableStateOf(Rect.Zero) }
    val density = LocalDensity.current
    val hourPx = with(density) { HOUR.toPx() }
    val startHour = remember(board) {
        (listOf(7 * 60) + board.fixed.map { it.start } + board.activities.mapNotNull { it.start }).min() / 60
    }
    fun minuteAt(y: Float): Int {
        val raw = startHour * 60 + ((y - timelineContent.top) / hourPx * 60).roundToInt()
        return ((raw + SNAP / 2) / SNAP * SNAP).coerceIn(0, 24 * 60 - SNAP)
    }
    fun drop(d: Drag) {
        val top = d.pointer.y - d.grab.y
        when {
            timelineView.contains(d.pointer) -> repo.setStart(d.act.uid, minuteAt(top))
            listArea.contains(d.pointer) && d.act.start != null -> repo.setStart(d.act.uid, null)
        }
        drag = null
    }

    var addAt by remember { mutableStateOf<Int?>(null) }
    AwayDialog(repo, tracker, running)

    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow() }) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // antetul: ziua, navigarea, închiderea zilei
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${DAYS_FULL[day.dayOfWeek.value - 1]}, ${day.dayOfMonth} ${MONTHS_FULL[day.monthValue - 1]}",
                        fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "${duration(board.plannedMinutes)} planificat din ~${duration(board.capacity)} cât încape" +
                                if (board.fixedMinutes > 0) " · ${duration(board.fixedMinutes)} fixe" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { day = day.minusDays(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Ziua dinainte") }
                OutlinedButton(onClick = { day = today }, enabled = day != today) { Text("Azi") }
                IconButton(onClick = { day = day.plusDays(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Ziua următoare") }
                Spacer(Modifier.width(12.dp))
                if (openToClose > 0) {
                    FilledTonalButton(onClick = { UiState.closeDay = true }) {
                        Icon(Icons.Filled.NightsStay, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text("Închide ziua · $openToClose")
                    }
                }
            }
            Box(Modifier.width(420.dp)) { LoadBar(board.plannedMinutes, board.capacity, board.load) }

            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                // ---- stânga: fără oră ----
                Column(
                    Modifier.width(300.dp).fillMaxHeight().onGloballyPositioned { listArea = it.boundsInWindow() }
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AddField(placeholder = "Adaugă în ziua asta (licență 2h la 15)") { text ->
                        repo.add(day, text)?.let { UiState.selected = it }
                    }
                    val loose = board.activities.filter { it.start == null }
                    SectionLabel("Fără oră", loose.size)
                    if (loose.isEmpty()) Hint("Ce adaugi fără oră apare aici. Trage pe orar ca să-i dai o oră.")
                    loose.forEach { a ->
                        DraggableItem(a, hidden = drag?.act?.uid == a.uid, onDragStart = { drag = it }, onDrag = { drag?.pointer = it }, onDrop = { drag?.let(::drop) }) {
                            ListCard(a, colorOf(a), running?.activityUid == a.uid, selected = UiState.selected == a.uid)
                        }
                    }
                    if (overdue.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        SectionLabel("Rămase din zilele trecute", overdue.size)
                        overdue.forEach { a ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { ListCard(a, colorOf(a), false, UiState.selected == a.uid, subtitle = dayName(a.date, today)) }
                                TextButton(onClick = { repo.move(a.uid, today) }) { Text("Pe azi") }
                            }
                        }
                    }
                }

                // ---- mijloc: orarul ----
                Surface(
                    shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .then(if (drag != null && timelineView.contains(drag!!.pointer)) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp)) else Modifier)
                ) {
                    val scroll = rememberScrollState()
                    // la deschidere: cu o oră înainte de acum (azi) sau de primul lucru din zi
                    LaunchedEffect(day, startHour) {
                        val target = if (day == today) LocalTime.now().let { it.hour * 60 + it.minute } - 60
                        else (board.fixed.map { it.start } + board.activities.mapNotNull { it.start }).minOrNull()?.minus(30) ?: 8 * 60
                        scroll.scrollTo(((target - startHour * 60) / 60f * hourPx).roundToInt().coerceAtLeast(0))
                    }
                    Box(Modifier.fillMaxSize().onGloballyPositioned { timelineView = it.boundsInWindow() }.verticalScroll(scroll)) {
                        Timeline(
                            day = day, today = today, startHour = startHour, board = board, running = running,
                            colorOf = ::colorOf, dragging = drag?.act?.uid,
                            onContentPositioned = { timelineContent = it },
                            onEmptyClick = { y -> addAt = minuteAt(y) },
                            onDragStart = { drag = it }, onDrag = { drag?.pointer = it }, onDrop = { drag?.let(::drop) }
                        )
                    }
                }

                // ---- dreapta: acum + detalii ----
                Column(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    NowCard(repo, tracker, running)
                    val sel = UiState.selected?.let { uid -> remember(version, uid) { repo.act(uid) } }
                    if (sel != null) DetailsPanel(repo, sel, onClose = { UiState.selected = null })
                    else Hint("Clic pe o activitate ca s-o vezi și s-o modifici: ora, durata, categoria, cât îți ia de obicei.")
                }
            }
        }

        // copia care urmează mouse-ul, cu ora la care ar ajunge
        drag?.let { d ->
            val topLeft = d.pointer - d.grab - Offset(root.left, root.top)
            Box(Modifier.offset { IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()) }.width(with(density) { d.size.width.toDp() })) {
                Column {
                    if (timelineView.contains(d.pointer)) {
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                            Text(hm(minuteAt(d.pointer.y - d.grab.y)), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                    ListCard(d.act, colorOf(d.act), false, selected = false, lifted = true)
                }
            }
        }
    }

    addAt?.let { minute -> AddAtDialog(day, minute, onAdd = { text -> repo.add(day, text, minute)?.let { UiState.selected = it } }, onClose = { addAt = null }) }
    if (UiState.closeDay) CloseDayDialog(repo) { UiState.closeDay = false }
}

// ---- orarul ----

private data class Placed(val act: DesktopRepo.Act, val start: Int, val end: Int, var lane: Int = 0, var lanes: Int = 1)

/** Activitățile care se suprapun stau una lângă alta (pe benzi), nu una peste alta. */
private fun lay(acts: List<DesktopRepo.Act>): List<Placed> {
    val items = acts.filter { it.start != null }.map { Placed(it, it.start!!, it.start + it.minutes.coerceAtLeast(SNAP)) }.sortedBy { it.start }
    val cluster = mutableListOf<Placed>()
    val laneEnds = mutableListOf<Int>()
    var clusterEnd = -1
    fun close() { cluster.forEach { it.lanes = laneEnds.size }; cluster.clear(); laneEnds.clear() }
    for (p in items) {
        if (p.start >= clusterEnd) close()
        val lane = laneEnds.indexOfFirst { it <= p.start }.let { if (it < 0) { laneEnds += 0; laneEnds.lastIndex } else it }
        laneEnds[lane] = p.end
        p.lane = lane
        cluster += p
        clusterEnd = maxOf(clusterEnd, p.end)
    }
    close()
    return items
}

@Composable
private fun Timeline(
    day: LocalDate, today: LocalDate, startHour: Int, board: DesktopRepo.Day, running: DesktopRepo.Session?,
    colorOf: (DesktopRepo.Act) -> Color, dragging: String?,
    onContentPositioned: (Rect) -> Unit, onEmptyClick: (Float) -> Unit,
    onDragStart: (Drag) -> Unit, onDrag: (Offset) -> Unit, onDrop: () -> Unit
) {
    val hours = 24 - startHour
    fun y(minute: Int) = HOUR * ((minute - startHour * 60) / 60f)
    var contentTop by remember { mutableStateOf(0f) }

    Box(Modifier.fillMaxWidth().height(HOUR * hours).padding(end = 12.dp)) {
        // liniile orelor
        for (h in 0 until hours) {
            Row(Modifier.offset(y = HOUR * h).fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(
                    "%02d:00".format(startHour + h), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(56.dp).padding(start = 12.dp).offset(y = (-7).dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }

        // zona cu activitățile: un clic pe gol adaugă la ora aceea
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(start = 60.dp)
                .onGloballyPositioned { val b = it.boundsInWindow(); contentTop = b.top; onContentPositioned(b) }
                .pointerInput(day) { detectTapGestures { pos -> onEmptyClick(contentTop + pos.y) } }
        ) {
            val width = maxWidth
            board.fixed.forEach { b -> FixedBlock(b, Modifier.offset(y = y(b.start)).height(HOUR * ((b.end - b.start) / 60f)).fillMaxWidth()) }
            lay(board.activities).forEach { p ->
                val laneWidth = width / p.lanes
                Box(
                    Modifier.offset(x = laneWidth * p.lane, y = y(p.start)).width(laneWidth).height(HOUR * ((p.end - p.start) / 60f)).padding(end = 4.dp, bottom = 2.dp)
                ) {
                    DraggableItem(p.act, hidden = dragging == p.act.uid, onDragStart = onDragStart, onDrag = onDrag, onDrop = onDrop) {
                        TimeBlock(p.act, colorOf(p.act), running?.activityUid == p.act.uid, UiState.selected == p.act.uid)
                    }
                }
            }
            // linia „acum”
            if (day == today) {
                var now by remember { mutableStateOf(LocalTime.now()) }
                LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalTime.now() } }
                val minute = now.hour * 60 + now.minute
                if (minute >= startHour * 60) {
                    Row(Modifier.offset(x = (-6).dp, y = y(minute) - 5.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
                        Box(Modifier.weight(1f).height(2.dp).background(MaterialTheme.colorScheme.error))
                    }
                }
            }
        }
    }
}

@Composable
private fun FixedBlock(b: Availability.Block, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), modifier = modifier.padding(end = 4.dp, bottom = 2.dp)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Icon(Icons.Filled.Lock, null, Modifier.size(12.dp).offset(y = 2.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(6.dp))
            Column {
                Text(b.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${hm(b.start)}–${hm(b.end)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun TimeBlock(a: DesktopRepo.Act, color: Color, running: Boolean, selected: Boolean) {
    val done = !a.open
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background(color.copy(alpha = if (done) 0.10f else 0.20f))
            .then(if (selected) Modifier.border(2.dp, color, shape) else Modifier)
            .clickable { UiState.selected = a.uid }
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color.copy(alpha = if (done) 0.4f else 1f)))
        Column(Modifier.padding(start = 12.dp, end = 8.dp, top = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (done) { Icon(Icons.Filled.CheckCircle, null, Modifier.size(13.dp), tint = color); Spacer(Modifier.width(4.dp)) }
                if (running) { Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)); Spacer(Modifier.width(6.dp)) }
                Text(
                    a.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null
                )
            }
            if (a.minutes >= 30) {
                Text(
                    "${hm(a.start ?: 0)}–${hm((a.start ?: 0) + a.minutes)} · ${duration(a.minutes)}" + if (running) " · rulează" else "",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
                )
            }
        }
    }
}

// ---- lista din stânga ----

@Composable
private fun SectionLabel(text: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 0.8.sp)
        Spacer(Modifier.width(6.dp))
        Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ListCard(a: DesktopRepo.Act, color: Color, running: Boolean, selected: Boolean, subtitle: String? = null, lifted: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    val done = !a.open
    Surface(
        shape = shape,
        color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shadowElevation = if (lifted) 10.dp else 1.dp,
        modifier = Modifier.fillMaxWidth().clip(shape)
            .then(if (selected) Modifier.border(2.dp, color, shape) else Modifier)
            .clickable { UiState.selected = a.uid }
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(color.copy(alpha = if (done) 0.4f else 1f)))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(
                    a.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    listOfNotNull(subtitle, duration(a.minutes), "rulează".takeIf { running }).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Un element care se poate trage (din listă pe orar, sau pe orar la altă oră). Cele terminate stau pe loc. */
@Composable
private fun DraggableItem(
    a: DesktopRepo.Act, hidden: Boolean,
    onDragStart: (Drag) -> Unit, onDrag: (Offset) -> Unit, onDrop: () -> Unit,
    content: @Composable () -> Unit
) {
    var position by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.alpha(if (hidden) 0.3f else 1f)
            .onGloballyPositioned { position = it.positionInWindow(); size = it.size }
            .then(
                if (a.open) Modifier.pointerInput(a.uid) {
                    detectDragGestures(
                        onDragStart = { g -> pointer = position + g; onDragStart(Drag(a, g, size).also { it.pointer = pointer }) },
                        onDrag = { change, delta -> change.consume(); pointer += delta; onDrag(pointer) },
                        onDragEnd = onDrop,
                        onDragCancel = onDrop
                    )
                } else Modifier
            )
    ) { content() }
}

// ---- dreapta: cronometrul ----

@Composable
private fun NowCard(repo: DesktopRepo, tracker: WorkTracker, running: DesktopRepo.Session?) {
    val act = running?.let { r -> repo.act(r.activityUid) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running?.uid) { while (running != null) { now = System.currentTimeMillis(); delay(1_000) } }
    Surface(shape = RoundedCornerShape(24.dp), color = if (act != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ACUM", style = MaterialTheme.typography.labelMedium, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (running != null && act != null) {
                val s = repo.sessionsOf(act.uid).sumOf { (it.endedAt ?: now) - it.startedAt } / 1000
                Text(act.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60), fontFamily = Fraunces, fontSize = 40.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("din ${duration(act.plannedMinutes)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                }
                LinearProgressIndicator(
                    progress = { (s / 60f / act.plannedMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = if (s / 60 > act.plannedMinutes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface, drawStopIndicator = {}
                )
                val distracted = remember(tracker.version, running.uid) { tracker.distractionSeconds(running.startedAt, now) / 60 }
                if (distracted > 0) Text("din care ${duration(distracted.toInt())} distrageri", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { repo.stopTimer() }) { Text("Pauză") }
                    Button(onClick = { repo.finish(act.uid) }) { Text("Gata") }
                    IconButton(onClick = { UiState.focusWindow = true }) { Icon(Icons.Filled.PictureInPictureAlt, "Fereastra de concentrare") }
                }
            } else {
                Text("Nimic nu rulează.", style = MaterialTheme.typography.titleMedium)
                Text("Alege o activitate și apasă ▶ Pornește. Cronometrul se vede și pe telefon.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Cronometrul merge, dar de 20 de minute nu mai lucrezi (plecat sau pe distrageri): pauză sau lucrai altfel? */
@Composable
private fun AwayDialog(repo: DesktopRepo, tracker: WorkTracker, running: DesktopRepo.Session?) {
    val act = running?.let { r -> repo.act(r.activityUid) } ?: return
    val now = System.currentTimeMillis()
    val awaySince = remember(tracker.version, running.uid) {
        tracker.awaySince()?.takeIf { it >= running.startedAt && now - it >= AWAY_ASK_MILLIS }
    }
    var answeredFor by remember { mutableStateOf<Long?>(null) }
    if (awaySince == null || answeredFor == awaySince) return
    AlertDialog(
        onDismissRequest = { answeredFor = awaySince },
        title = { Text("Pauză sau lucrai la altceva?", fontFamily = Fraunces) },
        text = {
            Text("Cronometrul pentru „${act.title}” merge, dar de la ${tracker.timeOf(awaySince)} n-ai mai lucrat la calculator (${duration(((now - awaySince) / 60_000).toInt())}).")
        },
        confirmButton = { Button(onClick = { repo.excludeBreak(awaySince); answeredFor = awaySince }) { Text("A fost pauză, scade-o") } },
        dismissButton = { TextButton(onClick = { answeredFor = awaySince }) { Text("Lucram (de ex. pe hârtie)") } }
    )
}

/** Clic pe un loc gol din orar: „Adaugă la 14:30”. */
@Composable
private fun AddAtDialog(day: LocalDate, minute: Int, onAdd: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp).width(420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Adaugă ${dayName(day)} la ${hm(minute)}", fontFamily = Fraunces, style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    placeholder = { Text("laborator 1h 30") }, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) false
                        else when (e.key) {
                            Key.Enter -> { if (text.isNotBlank()) { onAdd(text); onClose() }; true }
                            Key.Escape -> { onClose(); true }
                            else -> false
                        }
                    }
                )
                Text("Durata o poți scrie în text (1h 30); altfel se presupune o oră.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** După cât timp fără lucru (cât merge cronometrul) întrebăm dacă a fost pauză. */
private const val AWAY_ASK_MILLIS = 20 * 60_000L
