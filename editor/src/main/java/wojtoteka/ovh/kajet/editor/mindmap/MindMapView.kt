package wojtoteka.ovh.kajet.editor.mindmap

import androidx.compose.ui.geometry.Offset

/**
 * Co widać na planszy: punkt mapy w jej lewym górnym rogu i przybliżenie.
 * Piksel ekranu to `(punkt mapy - x) * zoom`.
 */
data class BoardView(val x: Float, val y: Float, val zoom: Float)

/*
  Rachunki widoku planszy - bez Compose i bez stanu, żeby dało się je
  sprawdzić testem zamiast palcem na tablecie.
*/
object MindMapView {

    const val MIN_ZOOM = 0.25f
    const val MAX_ZOOM = 4f

    /**
     * Przybliżenie do [target], przy którym punkt mapy leżący pod [centre]
     * (w pikselach planszy) zostaje dokładnie tam, gdzie był.
     */
    fun zoomed(view: BoardView, target: Float, centre: Offset): BoardView =
        moved(view, target, from = centre, to = centre)

    /**
     * Gest dwoma palcami: [centre] to środek między palcami sprzed ruchu,
     * [pan] - o ile ten środek się przesunął, [scale] - ile razy palce się
     * rozeszły. To, co było pod palcami, zostaje pod palcami.
     */
    fun pinched(view: BoardView, centre: Offset, pan: Offset, scale: Float): BoardView =
        moved(view, view.zoom * scale, from = centre, to = centre + pan)

    /** Punkt mapy spod [from] ląduje pod [to], przy nowym przybliżeniu. */
    private fun moved(view: BoardView, target: Float, from: Offset, to: Offset): BoardView {
        val next = target.coerceIn(MIN_ZOOM, MAX_ZOOM)
        return BoardView(
            x = view.x + from.x / view.zoom - to.x / next,
            y = view.y + from.y / view.zoom - to.y / next,
            zoom = next,
        )
    }
}
