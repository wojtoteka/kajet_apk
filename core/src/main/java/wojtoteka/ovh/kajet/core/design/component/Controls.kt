package wojtoteka.ovh.kajet.core.design.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import wojtoteka.ovh.kajet.core.design.Kajet

@Composable
fun SettingSlider(
    name: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    readout: (Float) -> String = { "%.1f".format(it) },
    steps: Int = 0,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                style = Kajet.type.label,
                color = Kajet.colors.text,
                modifier = Modifier.weight(1f),
            )
            Text(readout(value), style = Kajet.type.meta, color = Kajet.colors.muted)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Kajet.colors.accent,
                activeTrackColor = Kajet.colors.accent,
                inactiveTrackColor = Kajet.colors.line,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.height(36.dp),
        )
    }
}

@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    name: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .border(1.dp, Kajet.colors.line, RoundedCornerShape(Kajet.dimens.corner)),
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .background(if (active) Kajet.colors.accentWash else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name(option),
                    style = Kajet.type.label,
                    color = if (active) Kajet.colors.accent else Kajet.colors.text,
                )
            }
        }
    }
}

@Composable
fun IconToggle(
    icon: ImageVector,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(44.dp)
            .background(
                if (checked) Kajet.colors.accentWash else Color.Transparent,
                RoundedCornerShape(Kajet.dimens.corner),
            )
            .clickable(role = Role.Switch, onClickLabel = description) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (checked) Kajet.colors.accent else Kajet.colors.text,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun ToolPanel(
    title: String,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val closeLabel = wojtoteka.ovh.kajet.core.text.LocalStrings.current.closePanel
    Column(
        modifier
            .background(Kajet.colors.sheet, RoundedCornerShape(Kajet.dimens.corner))
            .border(1.dp, Kajet.colors.line, RoundedCornerShape(Kajet.dimens.corner))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(title, modifier = Modifier.weight(1f))
            if (onClose != null) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clickable(onClickLabel = closeLabel, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        wojtoteka.ovh.kajet.core.design.icon.KajetIcons.Close,
                        contentDescription = closeLabel,
                        tint = Kajet.colors.muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        content()
    }
}

/**
 * Liczba między „−" a „+", którą da się też wpisać.
 *
 * Przyciski idą po jednym kroku, więc z 15 do 40 trzeba było stukać
 * dwadzieścia pięć razy, a suwak trafiał w liczbę dopiero za którymś razem.
 * Stuknięcie w liczbę otwiera klawiaturę cyfr z pustym polem (stara wartość
 * stoi w nim blado), wpisuje się nową, a „Gotowe", Enter albo wyjście z pola
 * ją przyjmuje. Wartość spoza [range] dosuwa się do brzegu, puste pole
 * zostawia, co było.
 *
 * Zmiana idzie dopiero po zatwierdzeniu, nie przy każdej cyfrze: w drodze do
 * „24" węzeł nie skacze przez „2", a cofanie ma jeden krok. Tak samo działa
 * pole rozmiaru na stronie (SizeInput w kajet_server).
 */
@Composable
fun SizeField(
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    width: Dp = 44.dp,
) {
    val focusManager = LocalFocusManager.current
    // Null: pole nie jest pisane i pokazuje bieżącą wartość.
    var draft by remember { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }

    fun commit() {
        val typed = draft?.toIntOrNull()
        draft = null
        if (typed != null) {
            val next = typed.coerceIn(range)
            if (next != value) onChange(next)
        }
    }

    val shape = RoundedCornerShape(6.dp)
    BasicTextField(
        value = draft ?: value.toString(),
        onValueChange = { typed -> draft = typed.filter(Char::isDigit).take(3) },
        singleLine = true,
        textStyle = Kajet.type.label.copy(color = Kajet.colors.text, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(Kajet.colors.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                commit()
                focusManager.clearFocus()
            },
        ),
        modifier = modifier
            .width(width)
            .height(36.dp)
            .background(if (focused) Kajet.colors.desk else Color.Transparent, shape)
            .border(1.dp, if (focused) Kajet.colors.accent else Kajet.colors.line, shape)
            .onFocusChanged { state ->
                if (state.isFocused == focused) return@onFocusChanged
                focused = state.isFocused
                // Wejście w pole: pisze się od zera, a nie dopisuje do starej
                // liczby. Wyjście: wpisane wchodzi, jak po „Gotowe".
                if (state.isFocused) draft = "" else commit()
            }
            .semantics { contentDescription = description },
        decorationBox = { field ->
            Box(Modifier.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                if (draft?.isEmpty() == true) {
                    Text(
                        text = value.toString(),
                        style = Kajet.type.label.copy(textAlign = TextAlign.Center),
                        color = Kajet.colors.muted,
                    )
                }
                field()
            }
        },
    )
}
