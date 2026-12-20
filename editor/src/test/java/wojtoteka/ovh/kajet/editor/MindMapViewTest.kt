package wojtoteka.ovh.kajet.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import wojtoteka.ovh.kajet.core.model.MindNode
import wojtoteka.ovh.kajet.editor.mindmap.BoardView
import wojtoteka.ovh.kajet.editor.mindmap.MindMapView

/*
  Widok planszy: skalowanie wokół palców, miejsce nowego węzła i dosuwanie
  tego, który schował się pod okienkiem albo klawiaturą.
*/
class MindMapViewTest {

    // Tablet w poziomie: okienko węzła stoi z lewej, u dołu planszy.
    private val board = Size(2800f, 1600f)
    private val panel = Rect(34f, 590f, 714f, 1566f)

    private fun BoardView.mapPoint(at: Offset) = Offset(x + at.x / zoom, y + at.y / zoom)

    private fun BoardView.onScreen(node: MindNode) = Rect(
        Offset((node.x - x) * zoom, (node.y - y) * zoom),
        Size(node.width * zoom, node.height * zoom),
    )

    private fun node(id: String, x: Float, y: Float, width: Float = 160f, height: Float = 64f) =
        MindNode(id = id, x = x, y = y, width = width, height = height)

    private fun overlap(a: MindNode, b: MindNode): Boolean =
        a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

    private fun assertNear(one: Offset, two: Offset) {
        assertThat(one.x).isWithin(0.05f).of(two.x)
        assertThat(one.y).isWithin(0.05f).of(two.y)
    }

    @Test
    fun `punkt mapy pod palcami zostaje pod palcami`() {
        var view = BoardView(x = 120f, y = -40f, zoom = 1.3f)
        var centre = Offset(1700f, 900f)
        val grabbed = view.mapPoint(centre)

        repeat(60) { step ->
            val pan = Offset(3f, -2f)
            view = MindMapView.pinched(view, centre, pan, scale = if (step < 30) 1.02f else 0.97f)
            centre += pan
            assertNear(view.mapPoint(centre), grabbed)
        }
    }

    @Test
    fun `na granicy przyblizenia mapa dalej trzyma sie palcow`() {
        val centre = Offset(2000f, 300f)
        for (scale in listOf(10f, 0.01f)) {
            val before = BoardView(10f, 20f, 2f)
            val after = MindMapView.pinched(before, centre, Offset.Zero, scale)

            assertThat(after.zoom).isAnyOf(MindMapView.MIN_ZOOM, MindMapView.MAX_ZOOM)
            assertNear(after.mapPoint(centre), before.mapPoint(centre))
        }
    }

    @Test
    fun `nowy wezel staje na srodku ekranu przy kazdym przyblizeniu`() {
        for (zoom in listOf(0.25f, 0.65f, 1f, 2.78f, 4f)) {
            val view = BoardView(-300f, 450f, zoom)
            val at = MindMapView.newNodePlace(view, emptyList(), board, panel)
            assertNear(view.onScreen(node("n", at.x, at.y)).center, Offset(1400f, 800f))
        }
    }

    @Test
    fun `gdy srodek zaslania okienko, nowy wezel staje obok albo nad nim`() {
        val view = BoardView(0f, 0f, 1f)
        // Tablet w pionie z wąską planszą i telefon z okienkiem na dole.
        val cases = listOf(
            Size(1200f, 900f) to Rect(34f, 100f, 714f, 866f),
            Size(950f, 1700f) to Rect(0f, 800f, 950f, 1700f),
        )
        for ((size, cover) in cases) {
            val at = MindMapView.newNodePlace(view, emptyList(), size, cover)
            val box = view.onScreen(node("n", at.x, at.y))
            assertThat(box.overlaps(cover)).isFalse()
            assertThat(Rect(Offset.Zero, size).contains(box.topLeft)).isTrue()
            assertThat(Rect(Offset.Zero, size).contains(box.bottomRight)).isTrue()
        }
    }

    @Test
    fun `wezly dodawane jeden po drugim nie staja na sobie`() {
        val view = BoardView(0f, 0f, 1f)
        val nodes = mutableListOf<MindNode>()
        repeat(40) { count ->
            val at = MindMapView.newNodePlace(view, nodes, board, panel)
            val next = node("n$count", at.x, at.y)
            assertThat(nodes.filter { overlap(it, next) }).isEmpty()
            nodes += next
        }
        // Dopóki jest gdzie, wszystkie na oczach i poza okienkiem.
        nodes.map { view.onScreen(it) }.forEach { box ->
            assertThat(box.overlaps(panel)).isFalse()
            assertThat(box.left).isAtLeast(0f)
            assertThat(box.bottom).isAtMost(board.height)
        }
    }

    @Test
    fun `widoczny wezel nie rusza planszy`() {
        val view = BoardView(0f, 0f, 1f)
        assertThat(MindMapView.revealed(view, node("n", 1500f, 700f), board, panel)).isNull()
    }

    @Test
    fun `wezel spod okienka i spod klawiatury wyjezdza na widok`() {
        val view = BoardView(0f, 0f, 1f)
        val small = Size(2800f, 700f)
        val raised = Rect(34f, 110f, 714f, 666f)
        val cases = listOf(
            Triple(node("pod okienkiem", 200f, 900f), board, panel),
            Triple(node("pod klawiatura", 1500f, 1000f), small, raised),
            Triple(node("za ekranem", 5000f, -3000f), board, panel),
        )
        for ((hidden, size, cover) in cases) {
            val shown = MindMapView.revealed(view, hidden, size, cover)!!
            val box = shown.onScreen(hidden)
            assertThat(box.overlaps(cover)).isFalse()
            assertThat(box.left).isAtLeast(0f)
            assertThat(box.top).isAtLeast(0f)
            assertThat(box.right).isAtMost(size.width)
            assertThat(box.bottom).isAtMost(size.height)
            // Za drugim razem plansza już stoi.
            assertThat(MindMapView.revealed(shown, hidden, size, cover)).isNull()
        }
    }

    @Test
    fun `plus przy wezle tez ma byc widac`() {
        val view = BoardView(0f, 0f, 1f)
        val atEdge = node("n", 2630f, 700f)

        assertThat(MindMapView.revealed(view, atEdge, board, panel)).isNull()
        val shown = MindMapView.revealed(view, atEdge, board, panel, beside = 90f)!!
        assertThat(shown.onScreen(atEdge).right + 90f).isAtMost(board.width)
    }

    @Test
    fun `wezel wiekszy niz ekran nie kreci plansza w kolko`() {
        val huge = node("n", 900f, 100f, width = 600f, height = 400f)
        var view = BoardView(0f, 0f, 4f)
        val small = Size(1000f, 600f)
        MindMapView.revealed(view, huge, small, null)?.let { view = it }
        assertThat(MindMapView.revealed(view, huge, small, null)).isNull()
    }

    @Test
    fun `dopasowana mapa miesci sie obok otwartego okienka`() {
        val nodes = listOf(node("a", -900f, -200f), node("b", 1400f, 2300f), node("c", 100f, 40f))
        for (cover in listOf(null, panel)) {
            val view = MindMapView.fitted(nodes, board, cover)
            nodes.map { view.onScreen(it) }.forEach { box ->
                if (cover != null) assertThat(box.overlaps(cover)).isFalse()
                assertThat(box.left).isAtLeast(0f)
                assertThat(box.top).isAtLeast(0f)
                assertThat(box.right).isAtMost(board.width)
                assertThat(box.bottom).isAtMost(board.height)
            }
        }
    }

    @Test
    fun `nowa galaz schodzi pod te, ktore juz stoja w kolumnie`() {
        val column = listOf(node("a", 300f, 0f), node("b", 300f, 88f), node("c", 300f, 176f))

        // Wszystkie na miejscu - nowa pod ostatnią.
        assertThat(MindMapView.vacantBelow(column, 300f, 0f, 160f, 64f)).isEqualTo(264f)
        // Środkowa zniknęła - nowa wchodzi w lukę, a nie na ostatnią.
        assertThat(MindMapView.vacantBelow(column - column[1], 300f, 0f, 160f, 64f)).isEqualTo(88f)
        // Pusta kolumna - tam, gdzie poproszono.
        assertThat(MindMapView.vacantBelow(column, 900f, 5f, 160f, 64f)).isEqualTo(5f)
    }

    @Test
    fun `granice przyblizenia licza sie od naturalnej wielkosci`() {
        val centre = Offset(700f, 400f)
        val far = MindMapView.pinched(BoardView(0f, 0f, 2f), centre, Offset.Zero, scale = 100f, natural = 2.125f)
        assertThat(far.zoom).isWithin(0.001f).of(MindMapView.MAX_ZOOM * 2.125f)
        assertNear(far.mapPoint(centre), BoardView(0f, 0f, 2f).mapPoint(centre))
    }

    @Test
    fun `mapa otwierana pierwszy raz nie jest przyblizona ponad sto procent`() {
        val single = MindMapView.fitted(listOf(node("a", 50f, 50f)), board, null, natural = 2.125f, closest = 1f)
        assertThat(single.zoom).isEqualTo(2.125f)
        assertNear(single.onScreen(node("a", 50f, 50f)).center, Offset(1400f, 800f))

        assertThat(MindMapView.fitted(emptyList(), board, null, natural = 2.125f).zoom).isEqualTo(2.125f)
    }
}
