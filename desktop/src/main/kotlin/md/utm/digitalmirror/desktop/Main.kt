package md.utm.digitalmirror.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import md.utm.digitalmirror.desktop.ui.FocusWindow
import md.utm.digitalmirror.desktop.ui.UiState

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "DigitalMirror",
        state = rememberWindowState(width = 1440.dp, height = 900.dp),
        onPreviewKeyEvent = UiState::onKey   // scurtăturile (Ctrl+K, Ctrl+1/2/3…), oriunde în fereastră
    ) {
        App()
    }
    // fereastra mică de concentrare, mereu deasupra (Ctrl+Shift+F sau clic pe cronometrul din bara laterală)
    val repo = UiState.repo
    if (UiState.focusWindow && repo != null) {
        FocusWindow(repo, Tracking.tracker) { UiState.focusWindow = false }
    }
}
