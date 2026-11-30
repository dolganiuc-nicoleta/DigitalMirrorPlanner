package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.desktop.tracking.ActiveWindow
import md.utm.digitalmirror.desktop.tracking.WorkTracker
import md.utm.digitalmirror.domain.WindowMatch
import java.time.LocalDate

private fun secs(s: Long): String = if (s in 1..59) "< 1 min" else duration(((s + 30) / 60).toInt())

/**
 * „Timp pe calculator azi”: cât ai lucrat, cât te-au tras distragerile, cât ai fost plecat, pe programe;
 * și propunerile: timpul lucrat la ceva ce seamănă cu o activitate de azi, adăugat cu un clic.
 */
@Composable
fun ComputerScreen(repo: DesktopRepo, tracker: WorkTracker) {
    val tv = tracker.version
    val rv = repo.version
    val today = LocalDate.now()
    val open = remember(rv) { repo.activities().filter { it.date == today && it.open } }
    val measured = remember(rv) { repo.sessions().map { it.startedAt to (it.endedAt ?: System.currentTimeMillis()) } }
    val suggestions = remember(tv, rv) { tracker.suggestions(open.associate { it.uid to it.title }, measured) }
    val totals = remember(tv) { tracker.totalsByApp() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentPadding = PaddingValues(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Timp pe calculator azi", fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Măsurat singur: ce program e în față și dacă stai la el. Titlurile ferestrelor rămân pe acest calculator; " +
                                "la telefon ajung doar minutele pe care le adaugi la o activitate.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(16.dp))
                Text("Măsurare", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                Switch(checked = tracker.enabled, onCheckedChange = { tracker.enabled = it })
            }
        }
        if (!ActiveWindow.isSupported) {
            item { Text("Măsurarea automată merge deocamdată doar pe Windows.", color = MaterialTheme.colorScheme.error) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Lucru", secs(tracker.secondsOf(WindowMatch.Kind.WORK)), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatTile("Distrageri", secs(tracker.secondsOf(WindowMatch.Kind.DISTRACTION)), MaterialTheme.colorScheme.error, Modifier.weight(1f))
                StatTile("Plecat / pauză", secs(tracker.secondsOf(WindowMatch.Kind.IDLE)), MaterialTheme.colorScheme.outline, Modifier.weight(1f))
            }
        }
        tracker.current?.let { now ->
            item {
                Text(
                    "Acum: ${WindowMatch.displayName(now.exe, now.title)} · ${WindowMatch.cleanTitle(now.title).ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }

        // propunerile: timp lucrat la ceva ce seamănă cu o activitate de azi
        if (suggestions.isNotEmpty()) {
            item { Text("Se potrivește cu activitățile tale", style = MaterialTheme.typography.titleMedium) }
            items(suggestions, key = { it.activityUid }) { s ->
                val act = open.firstOrNull { it.uid == s.activityUid } ?: return@items
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${secs(s.seconds)} la „${act.title}”?", fontWeight = FontWeight.SemiBold)
                            Text("din ${s.example}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(onClick = {
                            repo.addMeasured(act.uid, ((s.seconds + 30) / 60).toInt())
                            tracker.markAttributed(s.pieceKeys, act.uid)
                        }) { Text("Adaugă") }
                    }
                }
            }
        } else if (open.isNotEmpty()) {
            item {
                Text(
                    "Când lucrezi într-o fereastră care seamănă cu o activitate de azi (de ex. „Laborator PAD - Word”), apare aici propunerea să adaugi timpul.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // pe programe
        item { Text("Pe programe", style = MaterialTheme.typography.titleMedium) }
        if (totals.isEmpty()) item { Text("Încă nimic măsurat azi.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val longest = totals.maxOfOrNull { it.seconds }?.coerceAtLeast(1) ?: 1
        items(totals, key = { it.exe + it.kind }) { t ->
            val color = if (t.kind == WindowMatch.Kind.DISTRACTION) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        WindowMatch.displayName(t.exe, t.topTitles.firstOrNull()?.first.orEmpty()) + if (t.kind == WindowMatch.Kind.DISTRACTION) " · distragere" else "",
                        fontWeight = FontWeight.Medium, modifier = Modifier.width(200.dp)
                    )
                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(t.seconds.toFloat() / longest).clip(CircleShape).background(color))
                    }
                    Text(secs(t.seconds), modifier = Modifier.width(80.dp).padding(start = 12.dp))
                }
                t.topTitles.filter { it.first.isNotBlank() }.forEach { (title, s) ->
                    Text(
                        "   $title · ${secs(s)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, color: Color, modifier: Modifier) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = modifier) {
        Column(Modifier.padding(18.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium, color = color)
        }
    }
}
