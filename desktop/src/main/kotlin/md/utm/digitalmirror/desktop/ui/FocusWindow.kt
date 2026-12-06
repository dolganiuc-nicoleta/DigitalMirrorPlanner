package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.desktop.tracking.WorkTracker
import java.time.LocalDate

/**
 * Fereastra de concentrare: mică, mereu deasupra celorlalte, cu cronometrul și distragerile.
 * Lucrezi în Word sau în IDE și vezi tot timpul la ce lucrezi și cât a trecut, fără să comuți la aplicație.
 */
@Composable
fun FocusWindow(repo: DesktopRepo, tracker: WorkTracker?, onClose: () -> Unit) {
    val state = rememberWindowState(size = DpSize(340.dp, 230.dp), position = WindowPosition(Alignment.TopEnd))
    Window(onCloseRequest = onClose, state = state, title = "Concentrare", alwaysOnTop = true, resizable = false) {
        MirrorTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val version = repo.version
                val running = remember(version) { repo.running() }
                val act = remember(version) { running?.let { repo.act(it.activityUid) } }
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }

                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (running != null && act != null) {
                        val s = repo.sessionsOf(act.uid).sumOf { (it.endedAt ?: now) - it.startedAt } / 1000
                        Text(act.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60), fontFamily = Fraunces, fontSize = 38.sp)
                            Spacer(Modifier.width(8.dp))
                            Text("/ ${duration(act.plannedMinutes)}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                        }
                        val distracted = tracker?.let { remember(it.version, running.uid) { it.distractionSeconds(running.startedAt, now) / 60 } } ?: 0
                        val currentApp = tracker?.current?.let { md.utm.digitalmirror.domain.WindowMatch.displayName(it.exe, it.title) }
                        Text(
                            listOfNotNull(
                                currentApp?.let { "acum: $it" },
                                if (distracted > 0) "${duration(distracted.toInt())} distrageri" else null
                            ).joinToString(" · ").ifBlank { " " },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (distracted > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { repo.stopTimer() }) { Text("Pauză") }
                            Button(onClick = { repo.finish(act.uid) }) { Text("Gata") }
                        }
                    } else {
                        // nimic nu rulează: pornești direct de aici una dintre activitățile de azi
                        val open = remember(version) { repo.activities().filter { it.date == LocalDate.now() && it.open }.sortedBy { it.start ?: Int.MAX_VALUE } }
                        Text("Ce faci acum?", fontFamily = Fraunces, style = MaterialTheme.typography.titleLarge)
                        if (open.isEmpty()) Text("Nimic de făcut azi.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        open.take(4).forEach { a ->
                            Row(
                                Modifier.fillMaxWidth().clickable { repo.startTimer(a.uid) }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(a.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(duration(a.minutes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
