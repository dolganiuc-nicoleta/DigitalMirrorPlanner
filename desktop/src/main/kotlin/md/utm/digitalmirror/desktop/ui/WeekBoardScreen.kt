package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.domain.Availability
import md.utm.digitalmirror.domain.PeriodReport
import md.utm.digitalmirror.domain.WeekBoard
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Săptămânile pe ecran mare: 7 coloane (toate la vedere), săptămâna asta, următoarea și cea de după.
 * Tragi o sarcină cu mouse-ul în altă zi; un clic pe ea: Pornește / Gata / Anulează.
 */
@Composable
fun WeekBoardScreen(repo: DesktopRepo) {
    val today = LocalDate.now()
    val firstWeek = PeriodReport.weekStart(today)
    var offset by remember { mutableIntStateOf(0) }
    val weekStart = firstWeek.plusWeeks(offset.toLong())
    val version = repo.version                  // se redesenează la fiecare schimbare
    val days = remember(version, weekStart) { repo.days((0..6).map { weekStart.plusDays(it.toLong()) }) }
    val cats = remember(version) { repo.categories().associateBy { it.uid } }

    // tragerea: ce, unde e mouse-ul, unde l-am apucat
    var dragging by remember { mutableStateOf<DesktopRepo.Act?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var dragSize by remember { mutableStateOf(IntSize.Zero) }
    val columns = remember { mutableStateMapOf<LocalDate, Rect>() }
    var root by remember { mutableStateOf(Rect.Zero) }
    val hovered = dragging?.let { columns.entries.firstOrNull { it.value.contains(pointer) }?.key }

    var ai by remember { mutableStateOf<Pair<String, List<DesktopRepo.Move>>?>(null) }
    var aiBusy by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // antetul: săptămâna și echilibrarea cu AI
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { offset-- }, enabled = offset > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Săptămâna dinainte") }
            Column {
                Text(
                    when (offset) { 0 -> "Săptămâna asta"; 1 -> "Săptămâna viitoare"; else -> "Peste două săptămâni" },
                    fontFamily = Fraunces, style = MaterialTheme.typography.headlineSmall
                )
                val end = weekStart.plusDays(6)
                Text(
                    "${weekStart.dayOfMonth} ${MONTHS[weekStart.monthValue - 1]} – ${end.dayOfMonth} ${MONTHS[end.monthValue - 1]}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { offset++ }, enabled = offset < 2) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Săptămâna următoare") }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(
                enabled = !aiBusy,
                onClick = {
                    aiBusy = true
                    aiError = null
                    scope.launch {
                        try { ai = repo.balance(firstWeek, null) } catch (e: Exception) { aiError = e.message ?: "AI-ul nu a răspuns." }
                        aiBusy = false
                    }
                }
            ) {
                if (aiBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (aiBusy) "Mă uit pe săptămânile tale…" else "Echilibrează săptămânile")
            }
        }
        aiError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        // tabla
        Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow() }) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                days.forEach { day ->
                    val isToday = day.date == today
                    val target = hovered == day.date && dragging?.date != day.date
                    val shape = RoundedCornerShape(20.dp)
                    Surface(
                        shape = shape,
                        color = when {
                            target -> MaterialTheme.colorScheme.primaryContainer
                            isToday -> MaterialTheme.colorScheme.surfaceContainerHigh
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .then(if (target) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                            .onGloballyPositioned { columns[day.date] = it.boundsInWindow() }
                            .alpha(if (day.date.isBefore(today)) 0.6f else 1f)
                    ) {
                        Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    Availability.shortDayName(day.date.dayOfWeek.value - 1),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${day.date.dayOfMonth}", style = MaterialTheme.typography.titleLarge,
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (isToday) {
                                    Spacer(Modifier.width(6.dp))
                                    Text("azi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            LoadBar(day.plannedMinutes, day.capacity, day.load)
                            Text(
                                when {
                                    day.dayOff -> "zi liberă"
                                    else -> "${duration(day.plannedMinutes)} din ~${duration(day.capacity)}" +
                                            if (day.load == WeekBoard.Load.OVER) " · prea mult" else ""
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (day.load == WeekBoard.Load.OVER) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            day.fixed.forEach { b -> FixedCard(b) }
                            day.activities.forEach { a ->
                                DraggableCard(
                                    act = a,
                                    color = hexColor(a.categoryUid?.let { cats[it]?.colorHex }, MaterialTheme.colorScheme.primary),
                                    hidden = dragging?.uid == a.uid,
                                    running = repo.running()?.activityUid == a.uid,
                                    onStart = { repo.startTimer(a.uid) },
                                    onStop = { repo.stopTimer() },
                                    onFinish = { repo.finish(a.uid) },
                                    onCancel = { repo.cancel(a.uid) },
                                    onDragStart = { pos, g, size -> dragging = a; pointer = pos; grab = g; dragSize = size },
                                    onDrag = { pointer += it },
                                    onDragEnd = {
                                        val to = columns.entries.firstOrNull { it.value.contains(pointer) }?.key
                                        if (to != null && to != a.date) repo.move(a.uid, to)
                                        dragging = null
                                    }
                                )
                            }
                            if (!day.date.isBefore(today)) AddField(placeholder = "+ adaugă") { repo.add(day.date, it) }
                        }
                    }
                }
            }

            // copia care urmează mouse-ul
            dragging?.let { a ->
                val topLeft = pointer - grab - Offset(root.left, root.top)
                Box(Modifier.offset { IntOffset(topLeft.x.roundToInt(), topLeft.y.roundToInt()) }.width(with(androidx.compose.ui.platform.LocalDensity.current) { dragSize.width.toDp() })) {
                    ActivityCard(a, hexColor(a.categoryUid?.let { cats[it]?.colorHex }, MaterialTheme.colorScheme.primary), lifted = true, running = false)
                }
            }
        }
    }

    ai?.let { (summary, moves) ->
        AiMovesDialog(summary, moves, onApply = { m -> repo.move(m.uid, m.to) }, onDismiss = { ai = null })
    }
}

@Composable
private fun FixedCard(b: Availability.Block) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(6.dp))
            Column {
                Text(b.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${hm(b.start)}–${hm(b.end)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DraggableCard(
    act: DesktopRepo.Act,
    color: Color,
    hidden: Boolean,
    running: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onDragStart: (Offset, Offset, IntSize) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    var position by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var menu by remember { mutableStateOf(false) }
    val movable = act.state == "PLANNED" && !act.date.isBefore(LocalDate.now())
    Box(
        Modifier.fillMaxWidth().alpha(if (hidden) 0.25f else 1f)
            .onGloballyPositioned { position = it.positionInWindow(); size = it.size }
            .then(
                if (movable) Modifier.pointerInput(act.uid) {
                    detectDragGestures(
                        onDragStart = { g -> onDragStart(position + g, g, size) },
                        onDrag = { change, delta -> change.consume(); onDrag(delta) },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd
                    )
                } else Modifier
            )
    ) {
        ActivityCard(act, color, lifted = false, running = running, onClick = { menu = true })
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (act.open) {
                if (running) DropdownMenuItem(text = { Text("Oprește cronometrul") }, onClick = { menu = false; onStop() })
                else DropdownMenuItem(text = { Text("Pornește cronometrul") }, onClick = { menu = false; onStart() })
                DropdownMenuItem(text = { Text("Gata") }, onClick = { menu = false; onFinish() })
                DropdownMenuItem(text = { Text("Anulează", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onCancel() })
            } else {
                DropdownMenuItem(text = { Text("Terminată") }, onClick = { menu = false }, enabled = false)
            }
        }
    }
}

@Composable
fun ActivityCard(act: DesktopRepo.Act, color: Color, lifted: Boolean, running: Boolean, onClick: (() -> Unit)? = null) {
    val done = act.state == "DONE" || act.state == "PARTIAL"
    val shape = RoundedCornerShape(12.dp)
    Surface(
        shape = shape,
        color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shadowElevation = if (lifted) 10.dp else 1.dp,
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier)
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(color.copy(alpha = if (done) 0.4f else 0.9f)))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (done) {
                        Icon(Icons.Filled.CheckCircle, null, Modifier.size(13.dp), tint = color)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        act.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                        color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    (act.start?.let { "${hm(it)} · " } ?: "") + duration(act.minutes) + if (running) " · rulează" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Propunerile AI: fiecare cu de unde, unde și de ce; Mută / Nu. */
@Composable
private fun AiMovesDialog(summary: String, moves: List<DesktopRepo.Move>, onApply: (DesktopRepo.Move) -> Unit, onDismiss: () -> Unit) {
    var left by remember(moves) { mutableStateOf(moves) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.AutoAwesome, null) },
        title = { Text("Propunerile AI", fontFamily = Fraunces) },
        text = {
            Column(Modifier.widthIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (summary.isNotBlank()) Text(summary)
                if (left.isEmpty()) Text("Nu e nimic de mutat.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                left.forEach { m ->
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(m.title, fontWeight = FontWeight.Medium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(dayLabel(m.from), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(dayLabel(m.to), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                            }
                            if (m.reason.isNotBlank()) Text(m.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { onApply(m); left = left - m }) { Text("Mută") }
                                TextButton(onClick = { left = left - m }) { Text("Nu") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (left.isNotEmpty()) Button(onClick = { left.forEach(onApply); onDismiss() }) { Text("Acceptă toate (${left.size})") }
            else TextButton(onClick = onDismiss) { Text("Închide") }
        },
        dismissButton = { if (left.isNotEmpty()) TextButton(onClick = onDismiss) { Text("Închide") } }
    )
}

private fun dayLabel(d: LocalDate) = "${Availability.shortDayName(d.dayOfWeek.value - 1)} ${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
