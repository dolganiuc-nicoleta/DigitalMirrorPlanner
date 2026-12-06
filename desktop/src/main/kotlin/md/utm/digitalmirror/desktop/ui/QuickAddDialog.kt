package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import md.utm.digitalmirror.desktop.data.DesktopRepo
import md.utm.digitalmirror.domain.QuickCapture
import java.time.LocalDate

/**
 * Ctrl+K: adaugi de oriunde, scriind ca pe telefon („laborator 2h mâine la 15, sală 1h”).
 * Sub câmp vezi pe loc ce a înțeles aplicația: titlul, durata, ziua și ora fiecărei activități.
 */
@Composable
fun QuickAddDialog(repo: DesktopRepo, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val today = LocalDate.now()
    val items = remember(text) { QuickCapture.parse(text, today).filter { it.title.isNotBlank() } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    fun submit() {
        if (items.isEmpty()) return
        val uid = repo.add(today, text)
        // dacă e una singură, o deschidem în panou, ca s-o poți ajusta
        if (items.size == 1 && uid != null) { UiState.section = Section.TODAY; UiState.selected = uid }
        onClose()
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp, modifier = Modifier.width(620.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                    placeholder = { Text("laborator 2h mâine la 15, sală 1h") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.Enter -> { submit(); true }
                            Key.Escape -> { onClose(); true }
                            else -> false
                        }
                    }
                )
                if (items.isEmpty()) {
                    Text(
                        "Scrie una sau mai multe activități, separate prin virgulă. Poți spune durata (2h, 45 min), ziua (mâine, joi) și ora (la 15).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    items.forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.title.trim(), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text(
                                listOfNotNull(
                                    duration(item.minutes ?: 60) + if (item.minutes == null) " (presupus)" else "",
                                    dayName(item.date ?: today, today),
                                    item.startMinute?.let { "la ${hm(it)}" }
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KeyHint("Enter"); Spacer(Modifier.width(6.dp))
                    Text("adaugă", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    KeyHint("Esc"); Spacer(Modifier.width(6.dp))
                    Text("închide", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
