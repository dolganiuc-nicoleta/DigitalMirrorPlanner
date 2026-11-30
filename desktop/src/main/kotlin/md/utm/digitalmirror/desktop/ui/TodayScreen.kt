package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import md.utm.digitalmirror.desktop.data.DesktopRepo
import java.time.LocalDate

/**
 * Azi, la calculator: ce rulează acum (cronometrul mare), apoi activitățile zilei cu Pornește / Gata.
 * Cronometrul pornit aici se vede pe telefon, și invers (prin sincronizare).
 */
@Composable
fun TodayScreen(repo: DesktopRepo, tracker: md.utm.digitalmirror.desktop.tracking.WorkTracker) {
    val today = LocalDate.now()
    val version = repo.version
    val day = remember(version) { repo.days(listOf(today)).first() }
    val cats = remember(version) { repo.categories().associateBy { it.uid } }
    val running = remember(version) { repo.running() }
    val runningAct = running?.let { r -> repo.activities().firstOrNull { it.uid == r.activityUid } }

    // ceasul care merge: se actualizează la fiecare secundă cât rulează cronometrul
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running?.uid) {
        while (running != null) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    // detectarea întreruperilor: cronometrul merge, dar de 20 de minute nu mai lucrezi (plecat sau pe distrageri)
    val awaySince = remember(tracker.version, running?.uid) {
        running?.let { r -> tracker.awaySince()?.takeIf { it >= r.startedAt && now - it >= AWAY_ASK_MILLIS } }
    }
    var answeredFor by remember { mutableStateOf<Long?>(null) }
    if (awaySince != null && answeredFor != awaySince && runningAct != null) {
        AlertDialog(
            onDismissRequest = { answeredFor = awaySince },
            title = { Text("Pauză sau lucrai la altceva?", fontFamily = Fraunces) },
            text = {
                Text(
                    "Cronometrul pentru „${runningAct.title}” merge, dar de la ${tracker.timeOf(awaySince)} " +
                            "n-ai mai lucrat la calculator (${duration(((now - awaySince) / 60_000).toInt())})."
                )
            },
            confirmButton = {
                Button(onClick = { repo.excludeBreak(awaySince); answeredFor = awaySince }) { Text("A fost pauză, scade-o") }
            },
            dismissButton = {
                TextButton(onClick = { answeredFor = awaySince }) { Text("Lucram (de ex. pe hârtie)") }
            }
        )
    }

    Row(Modifier.fillMaxSize().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        // stânga: ziua
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            var closing by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Azi, ${today.dayOfMonth} ${MONTHS_FULL[today.monthValue - 1]}", fontFamily = Fraunces, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                // activitățile deschise de azi și cele rămase din zilele trecute
                val openCount = remember(version) { repo.activities().count { it.open && !it.date.isAfter(today) } }
                if (openCount > 0) {
                    FilledTonalButton(onClick = { closing = true }) { Text("Închide ziua · $openCount") }
                }
            }
            if (closing) CloseDayDialog(repo) { closing = false }
            LoadBar(day.plannedMinutes, day.capacity, day.load)
            Text(
                "${duration(day.plannedMinutes)} planificat din ~${duration(day.capacity)} cât încape" +
                        if (day.fixedMinutes > 0) " · ${duration(day.fixedMinutes)} fixe" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AddField(placeholder = "Ce mai ai de făcut azi? (licență 2h la 15)") { repo.add(today, it) }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(day.activities, key = { it.uid }) { a ->
                    val isRunning = running?.activityUid == a.uid
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.start?.let(::hm) ?: "–", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(56.dp))
                        Box(Modifier.weight(1f)) {
                            ActivityCard(a, hexColor(a.categoryUid?.let { cats[it]?.colorHex }, MaterialTheme.colorScheme.primary), lifted = false, running = isRunning)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (a.open) {
                            if (isRunning) {
                                FilledTonalIconButton(onClick = { repo.stopTimer() }) { Icon(Icons.Filled.Pause, "Pauză") }
                            } else {
                                FilledTonalIconButton(onClick = { repo.startTimer(a.uid) }) { Icon(Icons.Filled.PlayArrow, "Pornește") }
                            }
                            IconButton(onClick = { repo.finish(a.uid) }) { Icon(Icons.Filled.Check, "Gata") }
                        } else Spacer(Modifier.width(96.dp))
                    }
                }
                if (day.activities.isEmpty()) {
                    item { Text("Nimic planificat azi. Scrie mai sus ce ai de făcut.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }

        // dreapta: ce rulează acum
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp, modifier = Modifier.width(360.dp)) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Acum", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (running != null && runningAct != null) {
                    val ms = repo.sessions().filter { it.activityUid == runningAct.uid }
                        .sumOf { (it.endedAt ?: now) - it.startedAt }
                    val s = ms / 1000
                    Text(runningAct.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60),
                        fontFamily = Fraunces, fontSize = 56.sp
                    )
                    Text("planificat ${duration(runningAct.plannedMinutes)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // modul de concentrare: cât din timpul cronometrului a fost pe distrageri (YouTube, Instagram…)
                    val tv = tracker.version
                    val distracted = remember(tv, running.uid) { tracker.distractionSeconds(running.startedAt, now) / 60 }
                    if (distracted > 0) {
                        Text("din care ${duration(distracted.toInt())} distrageri", color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { repo.stopTimer() }) { Text("Pauză") }
                        Button(onClick = { repo.finish(runningAct.uid) }) { Text("Gata") }
                    }
                } else {
                    Text("Nimic nu rulează.", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Apasă ▶ lângă o activitate. Cronometrul se vede și pe telefon.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** După cât timp fără lucru (cât merge cronometrul) întrebăm dacă a fost pauză. */
private const val AWAY_ASK_MILLIS = 20 * 60_000L
