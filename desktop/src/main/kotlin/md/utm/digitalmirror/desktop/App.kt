package md.utm.digitalmirror.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import md.utm.digitalmirror.desktop.data.AppDirs
import md.utm.digitalmirror.desktop.data.DesktopAuth
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.desktop.data.ServerApi
import md.utm.digitalmirror.desktop.tracking.WorkTracker
import md.utm.digitalmirror.desktop.ui.*
import java.io.File
import java.time.LocalDate

/** Măsurarea automată, comună ferestrelor (fereastra de concentrare arată și ea distragerile). */
object Tracking {
    var tracker by mutableStateOf<WorkTracker?>(null)
}

@Composable
fun App() {
    val auth = remember { DesktopAuth() }
    var session by remember { mutableStateOf(auth.restore()) }
    MirrorTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val s = session
            if (s == null) {
                LaunchedEffect(Unit) { UiState.repo = null }
                LoginScreen(onSignIn = { email, password -> session = auth.signIn(email, password) })
            } else {
                // un depozit pe cont; se reface la schimbarea contului
                val scope = rememberCoroutineScope()
                val repo = remember(s.uid) { DesktopRepo(ServerApi(auth), s.uid, scope).also { it.startAutoSync() } }
                // măsurarea automată: doar pe acest calculator, în folderul contului
                val tracker = remember(s.uid) { WorkTracker(File(AppDirs.forUser(s.uid), "tracking"), scope).also { it.start() } }
                LaunchedEffect(repo, tracker) { UiState.repo = repo; Tracking.tracker = tracker }
                Main(repo, tracker, email = s.email, onSignOut = {
                    tracker.save()
                    UiState.repo = null
                    UiState.focusWindow = false
                    auth.signOut()
                    session = null
                })
            }
        }
    }
}

@Composable
private fun Main(repo: DesktopRepo, tracker: WorkTracker, email: String, onSignOut: () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Sidebar(repo, email, onSignOut)
        Box(Modifier.fillMaxSize()) {
            when (UiState.section) {
                Section.TODAY -> TodayScreen(repo, tracker)
                Section.WEEKS -> WeekBoardScreen(repo)
                Section.COMPUTER -> ComputerScreen(repo, tracker)
            }
        }
    }
    if (UiState.quickAdd) QuickAddDialog(repo) { UiState.quickAdd = false }
}

/** Bara laterală: secțiunile, adăugarea rapidă, cum stai azi, ce rulează, sincronizarea și contul. */
@Composable
private fun Sidebar(repo: DesktopRepo, email: String, onSignOut: () -> Unit) {
    val scope = rememberCoroutineScope()
    val version = repo.version
    val today = LocalDate.now()
    val todays = remember(version) { repo.activities().filter { it.date == today && it.state != "ABANDONED" && it.state != "POSTPONED" } }
    val running = remember(version) { repo.running() }
    val runningAct = remember(version) { running?.let { r -> repo.act(r.activityUid) } }
    var showShortcuts by remember { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(248.dp).fillMaxHeight()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 12.dp)) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text("DM", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(10.dp))
                Text("DigitalMirror", fontFamily = Fraunces, style = MaterialTheme.typography.titleLarge)
            }

            // adăugarea rapidă, mereu la îndemână
            Surface(
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { UiState.quickAdd = true }
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Adaugă", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    KeyHint("Ctrl K")
                }
            }
            Spacer(Modifier.height(8.dp))

            NavItem(Icons.Filled.WbSunny, Section.TODAY, badge = todays.count { it.open }.takeIf { it > 0 }?.toString())
            NavItem(Icons.Filled.CalendarViewWeek, Section.WEEKS)
            NavItem(Icons.Filled.Computer, Section.COMPUTER)

            Spacer(Modifier.height(12.dp))
            DayProgress(todays)

            // ce rulează acum: un clic deschide fereastra de concentrare
            if (running != null && runningAct != null) {
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(running.uid) { while (true) { now = System.currentTimeMillis(); delay(1_000) } }
                val s = repo.sessionsOf(runningAct.uid).sumOf { (it.endedAt ?: now) - it.startedAt } / 1000
                Surface(
                    shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { UiState.focusWindow = true }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            Spacer(Modifier.width(6.dp))
                            Text("Rulează", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.weight(1f))
                            Text("%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60), fontFamily = Fraunces, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(runningAct.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("Clic: fereastra de concentrare", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // jos: scurtăturile, tema, sincronizarea, contul
            TextButton(onClick = { showShortcuts = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Filled.Keyboard, null, Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scurtături", style = MaterialTheme.typography.labelLarge)
            }
            ThemeSwitch()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { scope.launch { repo.syncNow() } }.padding(8.dp)) {
                Icon(if (repo.live) Icons.Filled.CloudDone else Icons.Filled.CloudQueue, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.width(8.dp))
                Text(if (repo.syncing) "Se sincronizează…" else repo.syncStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 2)
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                    Text(email.take(1).uppercase(), style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(8.dp))
                Text(email, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onSignOut) { Icon(Icons.AutoMirrored.Filled.Logout, "Ieși din cont", Modifier.size(18.dp)) }
            }
        }
    }

    if (showShortcuts) {
        AlertDialog(
            onDismissRequest = { showShortcuts = false },
            title = { Text("Scurtături", fontFamily = Fraunces) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UiState.shortcuts.forEach { (keys, what) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(140.dp)) { KeyHint(keys) }
                            Text(what)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showShortcuts = false }) { Text("Bine") } }
        )
    }
}

@Composable
private fun NavItem(icon: ImageVector, section: Section, badge: String? = null) {
    val selected = UiState.section == section
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable { UiState.section = section }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(section.label, Modifier.weight(1f), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        if (badge != null) {
            Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 7.dp, vertical = 1.dp)) {
                Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
            }
            Spacer(Modifier.width(6.dp))
        }
        Text(section.shortcut, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
    }
}

/** „Azi: 2 din 5 gata”, cu bulinele activităților și orele făcute. */
@Composable
private fun DayProgress(todays: List<DesktopRepo.Act>) {
    if (todays.isEmpty()) return
    val done = todays.filter { !it.open }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Azi", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("${done.size} din ${todays.size} gata", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(
                progress = { done.size.toFloat() / todays.size },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                drawStopIndicator = {}
            )
            Text(
                "${duration(done.sumOf { it.actualMinutes ?: it.plannedMinutes })} făcut din ${duration(todays.sumOf { it.minutes })}",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ThemeSwitch() {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(if (ThemeChoice.mode == ThemeChoice.Mode.DARK) Icons.Filled.DarkMode else Icons.Filled.LightMode, null, Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text("Tema: ${ThemeChoice.mode.label.lowercase()}", style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ThemeChoice.Mode.entries.forEach { m ->
                DropdownMenuItem(text = { Text(m.label) }, onClick = { ThemeChoice.set(m); open = false })
            }
        }
    }
}
