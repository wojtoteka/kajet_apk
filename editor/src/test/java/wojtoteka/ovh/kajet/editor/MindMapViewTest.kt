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
}
