package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.domain.HistoryEstimator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private fun sourceText(source: String?): String = when (source) {
    "TIMER" -> "din cronometru"
    "COMPUTER" -> "măsurat pe calculator"
    "MANUAL" -> "corectat de tine"
    "AS_PLANNED" -> "copiat din plan"
    "LOCATION" -> "din locație"
    else -> ""
}

private fun stateText(state: String): String = when (state) {
    "PLANNED" -> "De făcut"
    "IN_PROGRESS" -> "Începută"
    "DONE" -> "Gata"
    "PARTIAL" -> "Parțial"
    "POSTPONED" -> "Amânată"
    "ABANDONED" -> "Anulată"
    else -> state
}

/**
 * Panoul de detalii: tot ce ține de o activitate, într-un singur loc. Orice schimbare se salvează pe loc
 * și ajunge pe telefon în câteva secunde. Sus vezi și cât îți ia de obicei (din istoricul tău).
 */
@Composable
fun DetailsPanel(repo: DesktopRepo, a: DesktopRepo.Act, onClose: () -> Unit) {
    val cats = remember(repo.version) { repo.categories() }
    val cat = cats.firstOrNull { it.uid == a.categoryUid }
    val color = hexColor(cat?.colorHex, MaterialTheme.colorScheme.primary)
    val running = repo.running()?.activityUid == a.uid
    val estimate = remember(repo.version, a.uid) { repo.estimate(a) }
    val sessions = remember(repo.version, a.uid) { repo.sessionsOf(a.uid) }
    var confirmDelete by remember { mutableStateOf(false) }

    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(8.dp))
                Text(stateText(a.state).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Închide (Esc)", Modifier.size(18.dp)) }
            }

            // titlul: se salvează la Enter sau când pleci din câmp
            var title by remember(a.uid, a.title) { mutableStateOf(a.title) }
            OutlinedTextField(
                value = title, onValueChange = { title = it }, singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
                    .onFocusChanged { if (!it.isFocused && title != a.title) repo.setTitle(a.uid, title) }
                    .onPreviewKeyEvent { e -> if (e.key == Key.Enter && e.type == KeyEventType.KeyDown) { repo.setTitle(a.uid, title); true } else false }
            )

            // acțiunile principale
            if (a.open) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (running) OutlinedButton(onClick = { repo.stopTimer() }) { Icon(Icons.Filled.Pause, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pauză") }
                    else Button(onClick = { repo.startTimer(a.uid) }) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Pornește") }
                    FilledTonalButton(onClick = { repo.finish(a.uid) }) { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Gata") }
                }
            } else {
                OutlinedButton(onClick = { repo.reopen(a.uid) }) { Icon(Icons.Filled.Undo, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Redeschide") }
            }

            HorizontalDivider()

            // categoria
            Field("Categorie") {
                var open by remember { mutableStateOf(false) }
                Box {
                    AssistChip(
                        onClick = { open = true },
                        label = { Text(cat?.name ?: "Fără categorie") },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(color)) }
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        cats.forEach { c ->
                            DropdownMenuItem(
                                text = { Text(c.name) },
                                leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(hexColor(c.colorHex, MaterialTheme.colorScheme.primary))) },
                                onClick = { repo.setCategory(a.uid, c.uid); open = false }
                            )
                        }
                        DropdownMenuItem(text = { Text("Fără categorie") }, onClick = { repo.setCategory(a.uid, null); open = false })
                    }
                }
            }

            // ziua
            Field("Ziua") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { repo.move(a.uid, a.date.minusDays(1)) }, enabled = a.date.isAfter(LocalDate.now())) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "O zi mai devreme") }
                    Text(dayName(a.date), Modifier.widthIn(min = 96.dp), fontWeight = FontWeight.Medium)
                    IconButton(onClick = { repo.move(a.uid, a.date.plusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "O zi mai târziu") }
                }
            }

            // ora de început
            Field("Ora") {
                if (a.start == null) {
                    TextButton(onClick = {
                        val now = java.time.LocalTime.now()
                        val next = ((now.hour * 60 + now.minute) / 15 + 1) * 15
                        repo.setStart(a.uid, if (a.date == LocalDate.now()) next else 9 * 60)
                    }) { Text("Fără oră · setează") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Stepper(hm(a.start), onMinus = { repo.setStart(a.uid, a.start - 15) }, onPlus = { repo.setStart(a.uid, a.start + 15) })
                        TextButton(onClick = { repo.setStart(a.uid, null) }) { Text("Scoate") }
                    }
                }
            }

            // durata planificată
            Field("Durata") {
                Stepper(
                    duration(a.plannedMinutes),
                    onMinus = { repo.setPlanned(a.uid, a.plannedMinutes - if (a.plannedMinutes > 60) 15 else 5) },
                    onPlus = { repo.setPlanned(a.uid, a.plannedMinutes + if (a.plannedMinutes >= 60) 15 else 5) }
                )
            }

            // estimarea din istoric
            EstimateCard(estimate, a.plannedMinutes) { repo.setPlanned(a.uid, it) }

            // ce s-a întâmplat de fapt
            if (a.actualMinutes != null && a.actualMinutes > 0) {
                val diff = a.actualMinutes - a.plannedMinutes
                Text(
                    "Real: ${duration(a.actualMinutes)}" +
                            sourceText(a.data.optString("actualSource").takeIf { !a.data.isNull("actualSource") }).let { if (it.isBlank()) "" else " · $it" } +
                            if (diff != 0 && !a.open) " (${if (diff > 0) "+" else "−"}${duration(kotlin.math.abs(diff))} față de plan)" else "",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (sessions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Sesiuni", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    sessions.takeLast(6).forEach { s ->
                        val zone = ZoneId.systemDefault()
                        fun t(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }
                        val mins = (((s.endedAt ?: System.currentTimeMillis()) - s.startedAt + 30_000) / 60_000).toInt()
                        Text(
                            "${Instant.ofEpochMilli(s.startedAt).atZone(zone).toLocalDate().let { dayName(it) }} · ${t(s.startedAt)}–${s.endedAt?.let(::t) ?: "acum"} · ${duration(mins)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // notița
            var note by remember(a.uid) { mutableStateOf(a.data.optString("note")) }
            OutlinedTextField(
                value = note, onValueChange = { note = it }, minLines = 2, maxLines = 6,
                placeholder = { Text("Notițe (ce ai de făcut, linkuri…)") }, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && note != a.data.optString("note")) repo.setNote(a.uid, note) }
            )

            // mai rar folosite
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (a.open) {
                    TextButton(onClick = { repo.move(a.uid, a.date.plusDays(1)) }) { Text("Pe mâine") }
                    TextButton(onClick = { repo.cancel(a.uid) }) { Text("Anulează") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Icon(Icons.Filled.DeleteOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Șterge")
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Ștergi „${a.title}”?", fontFamily = Fraunces) },
            text = { Text("Dispare și de pe telefon, cu sesiunile de cronometru. Dacă doar n-o mai faci, alege „Anulează”: rămâne în istoric.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onClose(); repo.delete(a.uid) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Șterge") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Renunț") } }
        )
    }
}

@Composable
private fun Field(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(90.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        content()
    }
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onMinus, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Remove, "Mai puțin", Modifier.size(16.dp)) }
        Text(value, Modifier.widthIn(min = 76.dp).padding(horizontal = 8.dp), fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = onPlus, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Add, "Mai mult", Modifier.size(16.dp)) }
    }
}

/** „Din istoricul tău: ~1 h 40 (1 h 10 – 2 h 20)”, cu explicația și butonul de folosire. */
@Composable
private fun EstimateCard(e: HistoryEstimator.Estimate, planned: Int, onUse: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Insights, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text("Din istoricul tău", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (e.level == HistoryEstimator.Level.PRIOR) {
                Text("Încă nu am destule activități terminate ca asta. Estimarea ta rămâne; după câteva, îți spun cât durează de fapt.", style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            Text("~${duration(e.minutes)}  (${duration(e.lowMinutes)} – ${duration(e.highMinutes)})", fontFamily = Fraunces, style = MaterialTheme.typography.titleLarge)
            Text(
                when (e.level) {
                    HistoryEstimator.Level.ACTIVITY -> "din ${e.activityCount} ${if (e.activityCount == 1) "activitate la fel" else "activități la fel"}" +
                            (e.activityTypicalMinutes?.let { ", de obicei ${duration(it)}" } ?: "")
                    else -> e.categoryRatio?.let { r ->
                        val pct = ((r - 1) * 100).toInt()
                        when {
                            pct > 5 -> "în categoria asta durează de obicei cu ~$pct% mai mult decât estimezi"
                            pct < -5 -> "în categoria asta durează de obicei cu ~${-pct}% mai puțin decât estimezi"
                            else -> "în categoria asta estimezi de obicei bine"
                        }
                    } ?: "din activitățile din aceeași categorie"
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (kotlin.math.abs(e.minutes - planned) >= 10) {
                TextButton(onClick = { onUse(e.minutes) }, contentPadding = PaddingValues(0.dp)) { Text("Folosește ${duration(e.minutes)} în loc de ${duration(planned)}") }
            }
        }
    }
}
