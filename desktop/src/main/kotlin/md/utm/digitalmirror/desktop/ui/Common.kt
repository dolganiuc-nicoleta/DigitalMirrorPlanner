package md.utm.digitalmirror.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import md.utm.digitalmirror.domain.WeekBoard

val MONTHS = listOf("ian", "feb", "mar", "apr", "mai", "iun", "iul", "aug", "sep", "oct", "nov", "dec")
val MONTHS_FULL = listOf(
    "ianuarie", "februarie", "martie", "aprilie", "mai", "iunie",
    "iulie", "august", "septembrie", "octombrie", "noiembrie", "decembrie"
)
val DAYS_FULL = listOf("Luni", "Marți", "Miercuri", "Joi", "Vineri", "Sâmbătă", "Duminică")

fun hm(minute: Int) = "%d:%02d".format((minute / 60) % 24, minute % 60)

fun duration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${"%02d".format(minutes % 60)}"
}

fun hexColor(hex: String?, fallback: Color): Color =
    hex?.let { runCatching { Color(java.lang.Long.parseLong(it.removePrefix("#"), 16) or 0xFF000000) }.getOrNull() } ?: fallback

@Composable
fun loadColor(load: WeekBoard.Load): Color? = when (load) {
    WeekBoard.Load.EMPTY -> null
    WeekBoard.Load.OK -> MaterialTheme.colorScheme.primary
    WeekBoard.Load.FULL -> MaterialTheme.colorScheme.tertiary
    WeekBoard.Load.OVER -> MaterialTheme.colorScheme.error
}

/** Bara de încărcare a unei zile. */
@Composable
fun LoadBar(planned: Int, capacity: Int, load: WeekBoard.Load) {
    val ratio = if (capacity <= 0) (if (planned > 0) 1f else 0f) else (planned.toFloat() / capacity).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(CircleShape).background(loadColor(load) ?: Color.Transparent))
    }
}

/** „+ Adaugă”: scrii liber („licență 2h, sală 1h la 18”) și apeși Enter. */
@Composable
fun AddField(placeholder: String = "licență 2h, sală 1h la 18", onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
        textStyle = MaterialTheme.typography.bodyMedium,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) { onAdd(text); text = "" } }),
        // pe calculator, Enter adaugă
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.key == Key.Enter && e.type == KeyEventType.KeyDown && text.isNotBlank()) { onAdd(text); text = ""; true } else false
        }
    )
}

/** O tastă sau o combinație („Ctrl K”), ca în meniurile aplicațiilor de birou. */
@Composable
fun KeyHint(keys: String) {
    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
        Text(
            keys, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/** „joi 4 dec”, „azi”, „mâine”. */
fun dayName(date: java.time.LocalDate, today: java.time.LocalDate = java.time.LocalDate.now()): String = when (date) {
    today -> "azi"
    today.plusDays(1) -> "mâine"
    today.minusDays(1) -> "ieri"
    else -> "${DAYS_FULL[date.dayOfWeek.value - 1].lowercase()} ${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"
}
