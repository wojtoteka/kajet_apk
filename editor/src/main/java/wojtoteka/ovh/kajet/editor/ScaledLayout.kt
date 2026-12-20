package wojtoteka.ovh.kajet.editor

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * Zawartość układana raz, w mierze treści (jak przy 100%), i dopiero gotowa
 * skalowana do [zoom]. Zmiana przybliżenia nie układa napisu od nowa, więc
 * wiersze łamią się zawsze tak samo - w węźle mapy i w polu na kartce.
 */
internal fun Modifier.scaledFromContent(width: Float, height: Float, zoom: Float): Modifier =
    layout { measurable, _ ->
        val placeable = measurable.measure(
            Constraints.fixed(width.roundToInt().coerceAtLeast(1), height.roundToInt().coerceAtLeast(1)),
        )
        layout((width * zoom).roundToInt(), (height * zoom).roundToInt()) {
            placeable.placeWithLayer(0, 0) {
                scaleX = zoom
                scaleY = zoom
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }

/**
 * Ctrl+Z i Ctrl+Y (albo Ctrl+Shift+Z) w polu do pisania cofają notatkę.
 *
 * Pole Compose ma własną, osobną pamięć cofania. Bez tego skrót w polu i
 * strzałka na pasku cofały dwie różne rzeczy i potrafiły sobie przeszkadzać.
 */
internal fun Modifier.undoKeys(onUndo: () -> Unit, onRedo: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (!(event.isCtrlPressed || event.isMetaPressed)) return@onPreviewKeyEvent false
    val action = when (event.key) {
        Key.Z -> if (event.isShiftPressed) onRedo else onUndo
        Key.Y -> onRedo
        else -> return@onPreviewKeyEvent false
    }
    if (event.type == KeyEventType.KeyDown) action()
    true
}
