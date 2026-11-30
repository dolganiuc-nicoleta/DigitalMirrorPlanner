package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import md.utm.digitalmirror.desktop.data.DesktopRepo
import java.time.LocalDate

private val STATES = listOf("DONE" to "Gata", "PARTIAL" to "Parțial", "POSTPONED" to "Mâine", "ABANDONED" to "Renunț")

private fun sourceLabel(source: String?): String = when (source) {
    "TIMER" -> "din cronometru"
    "COMPUTER" -> "măsurat pe calculator"
    "AS_PLANNED" -> "cât ai planificat (nemăsurat)"
    "MANUAL" -> "corectat de tine"
    else -> ""
}

/**
 * „Închide ziua” la calculator: activitățile rămase deschise (azi și din zilele trecute), fiecare cu durata propusă
 * din cronometru sau din măsurarea automată. Confirmi totul cu un clic sau corectezi ce nu e bine;
 * la final vezi cât ai planificat față de cât a durat de fapt.
 */
@Composable
fun CloseDayDialog(repo: DesktopRepo, onClose: () -> Unit) {
    val today = LocalDate.now()
    val open = remember {
        repo.activities().filter { it.open && !it.date.isAfter(today) }.sortedWith(compareBy({ it.date }, { it.start ?: Int.MAX_VALUE }))
    }
    val decisions = remember { mutableStateMapOf<String, DesktopRepo.Closing>().apply { open.forEach { put(it.uid, repo.closingProposal(it)) } } }
    var result by remember { mutableStateOf<List<Pair<DesktopRepo.Act, DesktopRepo.Closing>>?>(null) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.width(680.dp).heightIn(max = 720.dp)) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val done = result
                if (done == null) {
                    Text("Închide ziua", fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium)
                    if (open.isEmpty()) {
                        Text("Totul e deja închis pe azi.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Button(onClick = onClose) { Text("Bine") } }
                        return@Column
                    }
                    Text(
                        "Am completat durata din cronometru și din ce s-a măsurat pe calculator. Corectează doar ce nu e bine.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(open, key = { it.uid }) { a ->
                            val c = decisions.getValue(a.uid)
                            ClosingRow(a, c, today) { decisions[a.uid] = it }
                        }
                    }
                    val closing = decisions.values.filter { it.state == "DONE" || it.state == "PARTIAL" }
                    val plan = open.filter { decisions[it.uid]?.state in setOf("DONE", "PARTIAL") }.sumOf { it.plannedMinutes }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Planificat ${duration(plan)} · real ${duration(closing.sumOf { it.minutes ?: 0 })}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClose) { Text("Mai târziu") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            val list = open.map { decisions.getValue(it.uid) }
                            repo.closeDay(list)
                            result = open.map { it to decisions.getValue(it.uid) }
                        }) { Text("Închide ziua") }
                    }
                } else {
                    Summary(done, onClose)
                }
            }
        }
    }
}

@Composable
private fun ClosingRow(a: DesktopRepo.Act, c: DesktopRepo.Closing, today: LocalDate, onChange: (DesktopRepo.Closing) -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val from = if (a.date != today) "din ${a.date.dayOfMonth} ${MONTHS_FULL[a.date.monthValue - 1]} · " else ""
                    Text("${from}planificat ${duration(a.plannedMinutes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (c.state == "DONE" || c.state == "PARTIAL") {
                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onChange(c.copy(minutes = ((c.minutes ?: 0) - 5).coerceAtLeast(0), source = "MANUAL")) }) {
                                Icon(Icons.Filled.Remove, "5 minute mai puțin")
                            }
                            Text(duration(c.minutes ?: 0), fontFamily = Fraunces, style = MaterialTheme.typography.titleLarge, modifier = Modifier.widthIn(min = 72.dp))
                            IconButton(onClick = { onChange(c.copy(minutes = (c.minutes ?: 0) + 5, source = "MANUAL")) }) {
                                Icon(Icons.Filled.Add, "5 minute mai mult")
                            }
                        }
                        Text(sourceLabel(c.source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                STATES.forEach { (state, label) ->
                    FilterChip(selected = c.state == state, onClick = { onChange(c.copy(state = state)) }, label = { Text(label) })
                }
            }
        }
    }
}

/** După închidere: oglinda zilei, planificat față de real, pe fiecare activitate făcută. */
@Composable
private fun Summary(result: List<Pair<DesktopRepo.Act, DesktopRepo.Closing>>, onClose: () -> Unit) {
    val closed = result.filter { it.second.state == "DONE" || it.second.state == "PARTIAL" }
    val plan = closed.sumOf { it.first.plannedMinutes }
    val real = closed.sumOf { it.second.minutes ?: 0 }
    val moved = result.count { it.second.state == "POSTPONED" }
    Text("Ziua e închisă", fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium)
    if (closed.isNotEmpty()) {
        val diff = real - plan
        Text(
            when {
                plan == 0 -> "Ai lucrat ${duration(real)}."
                kotlin.math.abs(diff) <= plan / 10 -> "Ai estimat bine: planificat ${duration(plan)}, a durat ${duration(real)}."
                diff > 0 -> "A durat cu ${duration(diff)} mai mult decât ai planificat (${duration(plan)} → ${duration(real)})."
                else -> "A durat cu ${duration(-diff)} mai puțin decât ai planificat (${duration(plan)} → ${duration(real)})."
            },
            style = MaterialTheme.typography.titleMedium
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            closed.forEach { (a, c) ->
                val d = (c.minutes ?: 0) - a.plannedMinutes
                Row {
                    Text(a.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${duration(a.plannedMinutes)} → ${duration(c.minutes ?: 0)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (d == 0) "" else (if (d > 0) "+" else "−") + duration(kotlin.math.abs(d)),
                        color = if (d > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(80.dp).padding(start = 12.dp)
                    )
                }
            }
        }
    }
    if (moved > 0) Text("${if (moved == 1) "O activitate a trecut" else "$moved activități au trecut"} pe mâine.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("Duratele reale ajung și pe telefon și îmbunătățesc estimările de data viitoare.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Button(onClick = onClose) { Text("Gata") } }
}
