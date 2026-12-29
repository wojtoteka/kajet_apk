package wojtoteka.ovh.kajet.ink

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.Rect
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.ShapeKind
import wojtoteka.ovh.kajet.core.model.TextBoxElement

/*
  Lasso łapie zdjęcia, pola tekstowe i kształty tą samą miarą co kreski:
  większość obiektu w obrysie.
*/
class PageObjectsTest {

    /** Prostokątny obrys lassa, zgodnie z ruchem wskazówek. */
    private fun lasso(left: Float, top: Float, right: Float, bottom: Float) =
        listOf(left, top, right, top, right, bottom, left, bottom)

    private val image = ImageElement(id = "z", asset = "a.png", x = 100f, y = 100f, width = 200f, height = 100f)
    private val field = TextBoxElement(id = "p", x = 100f, y = 300f, width = 220f, height = 44f, text = "Ala", color = 0)

    @Test
    fun `zdjecie w obrysie jest zlapane`() {
        assertThat(PageObjects.inLasso(image, lasso(80f, 80f, 320f, 220f))).isTrue()
    }

    @Test
    fun `zdjecie drasniete obrysem zostaje`() {
        // Obrys zahacza o lewą ćwiartkę zdjęcia - to za mało.
        assertThat(PageObjects.inLasso(image, lasso(0f, 0f, 150f, 300f))).isFalse()
        // Trzy czwarte zdjęcia w obrysie - to już większość.
        assertThat(PageObjects.inLasso(image, lasso(0f, 0f, 250f, 300f))).isTrue()
    }

    @Test
    fun `pole tekstowe lapie sie tak samo`() {
        assertThat(PageObjects.inLasso(field, lasso(90f, 290f, 330f, 350f))).isTrue()
        assertThat(PageObjects.inLasso(field, lasso(0f, 0f, 320f, 220f))).isFalse()
    }

    @Test
    fun `ksztalt liczy sie po obrysie, linia po calej dlugosci`() {
        val rect = ShapeElement(id = "k", kind = ShapeKind.RECTANGLE, x = 100f, y = 100f, width = 100f, height = 100f, color = 0)
        assertThat(PageObjects.inLasso(rect, lasso(90f, 90f, 210f, 210f))).isTrue()
        assertThat(PageObjects.inLasso(rect, lasso(90f, 90f, 140f, 210f))).isFalse()

        val line = ShapeElement(id = "l", kind = ShapeKind.LINE, x = 100f, y = 100f, width = 200f, height = 0f, color = 0)
        assertThat(PageObjects.inLasso(line, lasso(90f, 90f, 310f, 110f))).isTrue()
        // Złapana połowa linii to nie większość.
        assertThat(PageObjects.inLasso(line, lasso(90f, 90f, 200f, 110f))).isFalse()
    }

    @Test
    fun `za krotki obrys nie lapie niczego`() {
        assertThat(PageObjects.inLasso(image, listOf(0f, 0f, 500f, 500f))).isFalse()
    }

    @Test
    fun `ramka obejmuje wszystkie zaznaczone obiekty`() {
        val shape = ShapeElement(id = "k", kind = ShapeKind.RECTANGLE, x = 400f, y = 50f, width = 50f, height = 50f, color = 0, strokeWidth = 2f)
        val all = PageObjects.bounds(listOf(image), listOf(field), listOf(shape), setOf("z", "p", "k"))
        assertThat(all).hasSize(3)

        val box = PageObjects.union(all)!!
        assertThat(box.left).isEqualTo(100f)
        assertThat(box.top).isEqualTo(49f)
        assertThat(box.right).isEqualTo(451f)
        assertThat(box.bottom).isEqualTo(344f)

        // Nie zaznaczone nie wchodzą do ramki.
        assertThat(PageObjects.bounds(listOf(image), listOf(field), listOf(shape), setOf("p")))
            .containsExactly(Rect(100f, 300f, 320f, 344f))
        assertThat(PageObjects.union(emptyList())).isNull()
    }
}
