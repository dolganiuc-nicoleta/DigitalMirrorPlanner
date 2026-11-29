package md.utm.digitalmirror.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import md.utm.digitalmirror.desktop.data.DesktopAuth
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.desktop.data.ServerApi
import md.utm.digitalmirror.desktop.ui.Fraunces
import md.utm.digitalmirror.desktop.ui.LoginScreen
import md.utm.digitalmirror.desktop.ui.MirrorTheme
import md.utm.digitalmirror.desktop.ui.TodayScreen
import md.utm.digitalmirror.desktop.ui.WeekBoardScreen

private enum class Tab(val label: String) { TODAY("Azi"), WEEKS("Săptămâni"), COMPUTER("Calculator") }

@Composable
fun App() {
    val auth = remember { DesktopAuth() }
    var session by remember { mutableStateOf(auth.restore()) }
    MirrorTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val s = session
            if (s == null) {
                LoginScreen(onSignIn = { email, password -> session = auth.signIn(email, password) })
            } else {
                // un depozit pe cont; se reface la schimbarea contului
                val scope = rememberCoroutineScope()
                val repo = remember(s.uid) { DesktopRepo(ServerApi(auth), s.uid, scope).also { it.startAutoSync() } }
                // măsurarea automată: doar pe acest calculator, în folderul contului
                val tracker = remember(s.uid) {
                    md.utm.digitalmirror.desktop.tracking.WorkTracker(java.io.File(md.utm.digitalmirror.desktop.data.AppDirs.forUser(s.uid), "tracking"), scope).also { it.start() }
                }
                Main(repo, tracker, email = s.email, onSignOut = { tracker.save(); auth.signOut(); session = null })
            }
        }
    }
}

@Composable
private fun Main(repo: DesktopRepo, tracker: md.utm.digitalmirror.desktop.tracking.WorkTracker, email: String, onSignOut: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.TODAY) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxSize()) {
        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            Spacer(Modifier.height(12.dp))
            Text("DM", fontFamily = Fraunces, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(20.dp))
            NavigationRailItem(selected = tab == Tab.TODAY, onClick = { tab = Tab.TODAY }, icon = { Icon(Icons.Filled.WbSunny, null) }, label = { Text(Tab.TODAY.label) })
            NavigationRailItem(selected = tab == Tab.WEEKS, onClick = { tab = Tab.WEEKS }, icon = { Icon(Icons.Filled.CalendarViewWeek, null) }, label = { Text(Tab.WEEKS.label) })
            NavigationRailItem(selected = tab == Tab.COMPUTER, onClick = { tab = Tab.COMPUTER }, icon = { Icon(Icons.Filled.Computer, null) }, label = { Text(Tab.COMPUTER.label) })
            Spacer(Modifier.weight(1f))
            // starea sincronizării: discretă; un clic o forțează
            Text(
                if (repo.syncing) "Se sincronizează…" else repo.syncStatus,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.width(80.dp).clickable { scope.launch { repo.syncNow() } }.padding(4.dp)
            )
            Text(email, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, modifier = Modifier.width(80.dp).padding(4.dp))
            IconButton(onClick = onSignOut) { Icon(Icons.AutoMirrored.Filled.Logout, "Ieși din cont") }
            Spacer(Modifier.height(12.dp))
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            when (tab) {
                Tab.TODAY -> TodayScreen(repo, tracker)
                Tab.WEEKS -> WeekBoardScreen(repo)
                Tab.COMPUTER -> md.utm.digitalmirror.desktop.ui.ComputerScreen(repo, tracker)
            }
        }
    }
}
