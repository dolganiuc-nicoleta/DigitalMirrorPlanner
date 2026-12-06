package md.utm.digitalmirror.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import md.utm.digitalmirror.desktop.data.DesktopRepo

/** Secțiunile aplicației, cu scurtătura fiecăreia. */
enum class Section(val label: String, val shortcut: String) {
    TODAY("Azi", "Ctrl+1"), WEEKS("Săptămâni", "Ctrl+2"), COMPUTER("Calculator", "Ctrl+3")
}

/**
 * Starea interfeței, comună ferestrei principale și ferestrei mici de concentrare
 * (cele două ferestre trăiesc separat, dar trebuie să știe aceleași lucruri).
 */
object UiState {
    var section by mutableStateOf(Section.TODAY)
    var quickAdd by mutableStateOf(false)          // Ctrl+K
    var focusWindow by mutableStateOf(false)       // fereastra mică, mereu deasupra
    var closeDay by mutableStateOf(false)          // Ctrl+Shift+D
    var selected by mutableStateOf<String?>(null)  // activitatea deschisă în panoul de detalii
    var repo by mutableStateOf<DesktopRepo?>(null) // contul conectat (null = ecranul de intrare)

    /** Scurtăturile de tastatură, valabile oriunde în fereastra principală. */
    fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || repo == null) return false
        if (e.isCtrlPressed) when (e.key) {
            Key.K -> { quickAdd = true; return true }
            Key.One -> { section = Section.TODAY; return true }
            Key.Two -> { section = Section.WEEKS; return true }
            Key.Three -> { section = Section.COMPUTER; return true }
            Key.F -> if (e.isShiftPressed) { focusWindow = !focusWindow; return true }
            Key.D -> if (e.isShiftPressed) { section = Section.TODAY; closeDay = true; return true }
            else -> Unit
        }
        if (e.key == Key.Escape && selected != null && !quickAdd) { selected = null; return true }
        return false
    }

    val shortcuts = listOf(
        "Ctrl+K" to "adaugă rapid, de oriunde",
        "Ctrl+1 / 2 / 3" to "Azi / Săptămâni / Calculator",
        "Ctrl+Shift+F" to "fereastra de concentrare",
        "Ctrl+Shift+D" to "închide ziua",
        "Esc" to "închide panoul de detalii"
    )
}
