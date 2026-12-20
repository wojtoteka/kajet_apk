package wojtoteka.ovh.kajet.editor.mindmap

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import wojtoteka.ovh.kajet.core.model.MindNode
import kotlin.math.hypot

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

    /*
      [natural] to przybliżenie, które człowiek widzi jako 100%: jednostka mapy
      wielkości dp, czyli tyle, ile ma piksel na stronie. Dotąd 100% znaczyło
      jeden piksel ekranu - na tablecie węzeł miał wtedy kilkanaście milimetrów
      i każdą nową mapę trzeba było od razu powiększać.
    */

    /**
     * Przybliżenie do [target], przy którym punkt mapy leżący pod [centre]
     * (w pikselach planszy) zostaje dokładnie tam, gdzie był.
     */
    fun zoomed(view: BoardView, target: Float, centre: Offset, natural: Float = 1f): BoardView =
        moved(view, target, from = centre, to = centre, natural = natural)

    /**
     * Gest dwoma palcami: [centre] to środek między palcami sprzed ruchu,
     * [pan] - o ile ten środek się przesunął, [scale] - ile razy palce się
     * rozeszły. To, co było pod palcami, zostaje pod palcami.
     */
    fun pinched(view: BoardView, centre: Offset, pan: Offset, scale: Float, natural: Float = 1f): BoardView =
        moved(view, view.zoom * scale, from = centre, to = centre + pan, natural = natural)

    /** Punkt mapy spod [from] ląduje pod [to], przy nowym przybliżeniu. */
    private fun moved(view: BoardView, target: Float, from: Offset, to: Offset, natural: Float): BoardView {
        val next = target.coerceIn(MIN_ZOOM * natural, MAX_ZOOM * natural)
        return BoardView(
            x = view.x + from.x / view.zoom - to.x / next,
            y = view.y + from.y / view.zoom - to.y / next,
            zoom = next,
        )
    }

    /** Prostokąt węzła w pikselach planszy. */
    private fun BoardView.onScreen(x: Float, y: Float, width: Float, height: Float): Rect =
        Rect(Offset((x - this.x) * zoom, (y - this.y) * zoom), Size(width * zoom, height * zoom))

    /**
     * Część planszy, której nie zasłania okienko węzła [panel]: pas obok niego
     * albo nad nim, zależnie od tego, gdzie zostaje więcej miejsca.
     */
    fun freeArea(board: Size, panel: Rect?): Rect {
        val whole = Rect(Offset.Zero, board)
        if (panel == null) return whole
        val beside = Rect(panel.right.coerceIn(0f, board.width), 0f, board.width, board.height)
        val above = Rect(0f, 0f, board.width, panel.top.coerceIn(0f, board.height))
        val free = if (beside.width * beside.height > above.width * above.height) beside else above
        return if (free.width > 0f && free.height > 0f) free else whole
    }

    /**
     * Widok, w którym zaznaczony węzeł widać w całości - albo `null`, gdy już
     * go widać i plansza ma stać. Przesuwa tylko w tej osi, w której trzeba.
     * [beside] to piksele na prawo od węzła, które też mają być widoczne -
     * stoi tam plus do dodawania gałęzi.
     */
    fun revealed(
        view: BoardView,
        node: MindNode,
        board: Size,
        panel: Rect?,
        beside: Float = 0f,
    ): BoardView? {
        if (board.width <= 0f || board.height <= 0f) return null
        val box = view.onScreen(node.x, node.y, node.width, node.height)
            .let { it.copy(right = it.right + beside) }
        if (isClear(box, board, panel)) return null

        val free = freeArea(board, panel)
        val left = settled(box.left, box.right, free.left, free.right)
        val top = settled(box.top, box.bottom, free.top, free.bottom)
        if (left == box.left && top == box.top) return null
        return view.copy(x = node.x - left / view.zoom, y = node.y - top / view.zoom)
    }

    /**
     * Widok, w którym cała mapa mieści się w miejscu niezasłoniętym okienkiem.
     * [closest] - ile najwyżej wolno ją przybliżyć, w stosunku do [natural].
     */
    fun fitted(
        nodes: List<MindNode>,
        board: Size,
        panel: Rect?,
        natural: Float = 1f,
        closest: Float = MAX_ZOOM,
    ): BoardView {
        if (nodes.isEmpty() || board.width <= 0f || board.height <= 0f) return BoardView(0f, 0f, natural)
        val free = freeArea(board, panel)
        val left = nodes.minOf { it.x } - FIT_PAD
        val top = nodes.minOf { it.y } - FIT_PAD
        val width = nodes.maxOf { it.x + it.width } + FIT_PAD - left
        val height = nodes.maxOf { it.y + it.height } + FIT_PAD - top
        val zoom = minOf(free.width / width, free.height / height)
            .coerceIn(MIN_ZOOM * natural, closest * natural)
        return BoardView(
            x = left + width / 2f - free.center.x / zoom,
            y = top + height / 2f - free.center.y / zoom,
            zoom = zoom,
        )
    }

    private fun isClear(box: Rect, board: Size, panel: Rect?): Boolean =
        box.left >= 0f && box.top >= 0f && box.right <= board.width && box.bottom <= board.height &&
            (panel == null || !panel.overlaps(box))

    /** Początek odcinka po dosunięciu go do przedziału od [min] do [max]. */
    private fun settled(from: Float, to: Float, min: Float, max: Float): Float = when {
        from >= min && to <= max -> from
        // Węzeł większy niż wolne miejsce: gdy je wypełnia, nie ma co
        // poprawiać, a gdy nie - pokazujemy jego początek.
        to - from >= max - min -> if (from <= min && to >= max) from else min
        else -> (min + max - (to - from)) / 2f
    }

    /**
     * Lewy górny róg nowego węzła: środek tego, na co się właśnie patrzy.
     *
     * Środek planszy, a gdyby zasłoniło go tam okienko węzła - środek
     * wolnego miejsca. Gdy stoi tam już inny węzeł, nowy siada najbliżej, jak
     * się da, najpierw pod nim - nigdy na nim.
     */
    fun newNodePlace(
        view: BoardView,
        nodes: List<MindNode>,
        board: Size,
        panel: Rect?,
        width: Float = MindMapSizes.DEFAULT_WIDTH,
        height: Float = MindMapSizes.DEFAULT_HEIGHT,
    ): Offset {
        val free = freeArea(board, panel)
        val middle = Rect(Offset.Zero, board).center
        val inMiddle = Rect(
            offset = middle - Offset(width * view.zoom / 2f, height * view.zoom / 2f),
            size = Size(width * view.zoom, height * view.zoom),
        )
        val centre = if (isClear(inMiddle, board, panel)) middle else free.center
        val start = Offset(
            x = view.x + centre.x / view.zoom - width / 2f,
            y = view.y + centre.y / view.zoom - height / 2f,
        )

        val vacant = AROUND
            .asSequence()
            .map { (column, row) ->
                start + Offset(
                    x = column * (width + MindMapLayout.ROOM_GAP),
                    y = row * (height + MindMapLayout.ROOM_GAP),
                )
            }
            .filter { at -> nodes.none { it.touches(at.x, at.y, width, height) } }
            .toList()
        return vacant.firstOrNull { at ->
            isClear(view.onScreen(at.x, at.y, width, height), board, panel)
        } ?: vacant.firstOrNull() ?: start
    }

    /**
     * Wysokość, na której węzeł zmieści się w kolumnie od [y] w dół, nie
     * stając na żadnym z [nodes].
     */
    fun vacantBelow(nodes: List<MindNode>, x: Float, y: Float, width: Float, height: Float): Float {
        var top = y
        // Każdy krok schodzi pod kolejny węzeł, więc kroków jest najwyżej tyle,
        // ile węzłów.
        repeat(nodes.size) {
            val inTheWay = nodes.filter { it.touches(x, top, width, height) }
            if (inTheWay.isEmpty()) return top
            top = inTheWay.maxOf { it.y + it.height } + MindMapLayout.ROOM_GAP
        }
        return top
    }

    /** Czy węzeł zachodzi na prostokąt albo stoi tuż przy nim. */
    private fun MindNode.touches(x: Float, y: Float, width: Float, height: Float): Boolean {
        val gap = MindMapLayout.ROOM_GAP / 2f
        return x < this.x + this.width + gap && this.x < x + width + gap &&
            y < this.y + this.height + gap && this.y < y + height + gap
    }

    /** Miejsca dookoła środka, od najbliższego; przy równych najpierw w dół i w prawo. */
    private val AROUND: List<Pair<Int, Int>> = (-REACH..REACH)
        .flatMap { column -> (-REACH..REACH).map { row -> column to row } }
        .sortedWith(
            compareBy<Pair<Int, Int>> { (column, row) ->
                hypot(
                    column * (MindMapSizes.DEFAULT_WIDTH + MindMapLayout.ROOM_GAP),
                    row * (MindMapSizes.DEFAULT_HEIGHT + MindMapLayout.ROOM_GAP),
                )
            }.thenByDescending { (_, row) -> row }.thenByDescending { (column, _) -> column },
        )

    private const val REACH = 8

    /** Oddech wokół mapy przy zmieszczeniu jej całej w oknie. */
    private const val FIT_PAD = 40f
}
