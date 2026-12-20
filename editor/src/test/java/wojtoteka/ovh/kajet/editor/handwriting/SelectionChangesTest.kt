package wojtoteka.ovh.kajet.editor.handwriting

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.NoteKind
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.PageBackground
import wojtoteka.ovh.kajet.core.model.PageMode
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.ShapeKind
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import wojtoteka.ovh.kajet.editor.ChangeHistory
import wojtoteka.ovh.kajet.editor.page

/*
  Lasso rusza nie tylko kreski: zdjęcie, pole tekstowe i kształt złapane
  obrysem jadą razem z nimi, giną razem z nimi i wracają jednym „Cofnij".
*/
class SelectionChangesTest {

    @After
    fun emptyClipboard() = StrokeClipboard.clear()

    private fun stroke(id: String, vararg xy: Float): InkStroke {
        val points = ArrayList<Float>()
        for (i in xy.indices step 2) points += listOf(xy[i], xy[i + 1], 0f, 1f, 0f, 0f)
        return InkStroke(id = id, color = 0, size = 0f, points = points)
    }

    private val first = stroke("k1", 100f, 100f, 200f, 100f)
    private val other = stroke("k2", 400f, 600f, 500f, 600f)
    private val last = stroke("k3", 120f, 150f, 180f, 150f)
    private val photo = ImageElement(id = "z", asset = "zdjecie.png", x = 100f, y = 200f, width = 120f, height = 80f)
    private val field = TextBoxElement(id = "p", x = 100f, y = 300f, width = 200f, height = 40f, text = "Ala", color = 0)
    private val box = ShapeElement(id = "s", kind = ShapeKind.RECTANGLE, x = 250f, y = 100f, width = 50f, height = 50f, color = 0)
    private val farField = TextBoxElement(id = "q", x = 400f, y = 700f, width = 100f, height = 40f, color = 0)

    private val document = NoteDocument(
        id = "n",
        kind = NoteKind.HANDWRITTEN,
        title = "",
        createdAt = 0L,
        updatedAt = 0L,
        handwriting = HandwritingContent(
            pageMode = PageMode.A4,
            background = PageBackground.PLAIN,
            pages = listOf(
                NotePage(
                    id = "1",
                    strokes = listOf(first, other, last),
                    images = listOf(photo),
                    texts = listOf(field, farField),
                    shapes = listOf(box),
                ),
                NotePage(id = "2"),
            ),
        ),
    )

    private val strokes = setOf("k1", "k3")
    private val objects = setOf("z", "p", "s")

    @Test
    fun `przesuniecie rusza wszystko z ramki i cofa sie jednym krokiem`() {
        val sheet = document.page(0)!!
        val change = SelectionChanges.shift(0, sheet, strokes, objects, 10f, 20f)!!
        val history = ChangeHistory()

        val after = SelectionChanges.inPlace(document, change)
        history.record(change)
        val moved = after.page(0)!!

        assertThat(moved.images.single().x).isEqualTo(110f)
        assertThat(moved.images.single().y).isEqualTo(220f)
        assertThat(moved.texts.first { it.id == "p" }.y).isEqualTo(320f)
        assertThat(moved.shapes.single().x).isEqualTo(260f)
        // Spoza ramki nic się nie rusza.
        assertThat(moved.texts.first { it.id == "q" }).isEqualTo(farField)
        assertThat(moved.strokes[1]).isEqualTo(other)
        // Kreski zostają na swoich miejscach w spisie - to kolejność rysowania.
        assertThat(moved.strokes.map { it.id }).containsExactly("k1", "k2", "k3").inOrder()
        assertThat(moved.strokes[0].x(0)).isEqualTo(110f)

        val undone = history.undo(after)!!
        assertThat(undone).isEqualTo(document)
        assertThat(history.canUndo).isFalse()
    }

    @Test
    fun `same obiekty bez kresek tez sie przesuwaja`() {
        val change = SelectionChanges.shift(0, document.page(0)!!, emptySet(), setOf("z"), 5f, 5f)!!
        val after = SelectionChanges.inPlace(document, change)

        assertThat(after.page(0)!!.images.single().x).isEqualTo(105f)
        assertThat(after.page(0)!!.strokes).isEqualTo(document.page(0)!!.strokes)
        assertThat(SelectionChanges.shift(0, document.page(0)!!, emptySet(), emptySet(), 5f, 5f)).isNull()
    }

    @Test
    fun `przeprowadzka na nastepna strone zabiera zdjecie i pole`() {
        val change = SelectionChanges.move(document, from = 0, to = 1, strokes, objects, dx = 0f, dy = -100f)!!
        val history = ChangeHistory()

        val after = change.applyTo(document)
        history.record(change)
        val left = after.page(0)!!
        val arrived = after.page(1)!!

        assertThat(left.strokes).containsExactly(other)
        assertThat(left.images).isEmpty()
        assertThat(left.texts).containsExactly(farField)
        assertThat(left.shapes).isEmpty()
        assertThat(arrived.strokes.map { it.id }).containsExactly("k1", "k3").inOrder()
        assertThat(arrived.images.single().y).isEqualTo(100f)
        assertThat(arrived.texts.single().id).isEqualTo("p")
        assertThat(arrived.shapes.single().y).isEqualTo(0f)

        assertThat(history.undo(after)).isEqualTo(document)
    }

    @Test
    fun `usuniecie zaznaczenia zabiera obiekty i wraca w calosci`() {
        val change = SelectionChanges.removal(0, document.page(0)!!, strokes, objects)!!
        val after = change.applyTo(document)
        val sheet = after.page(0)!!

        assertThat(sheet.strokes).containsExactly(other)
        assertThat(sheet.images).isEmpty()
        assertThat(sheet.texts).containsExactly(farField)
        assertThat(sheet.shapes).isEmpty()
        assertThat(change.revert(after)).isEqualTo(document)
    }

    @Test
    fun `zaznaczenie do schowka i wklejenie z nowymi id`() {
        val picked = SelectionChanges.picked(document.page(0)!!, strokes, objects, from = "notatki/a")
        assertThat(picked.size).isEqualTo(5)
        assertThat(picked.onlyStrokes).isFalse()
        assertThat(picked.imagesFrom).isEqualTo("notatki/a")

        var next = 0
        val placed = StrokePlacement.pasted(picked, 300f, 400f, Sheet(NotePage.A4_WIDTH, NotePage.A4_HEIGHT)) {
            "nowe-${next++}"
        }
        assertThat(placed.size).isEqualTo(5)
        // Każda rzecz dostaje świeże id, a zdjęcie zostaje przy swoim pliku.
        val ids = placed.strokes.map { it.id } + placed.images.map { it.id } +
            placed.texts.map { it.id } + placed.shapes.map { it.id }
        assertThat(ids.toSet()).hasSize(5)
        assertThat(ids.none { it in strokes || it in objects }).isTrue()
        assertThat(placed.images.single().asset).isEqualTo("zdjecie.png")
        // Całość stoi środkiem w punkcie wklejenia.
        val outline = StrokePlacement.outline(placed)!!
        assertThat((outline.left + outline.right) / 2f).isWithin(0.01f).of(300f)
        assertThat((outline.top + outline.bottom) / 2f).isWithin(0.01f).of(400f)

        val change = SelectionChanges.arrival(1, document.page(1)!!, placed)!!
        val after = change.applyTo(document)
        assertThat(after.page(1)!!.images).hasSize(1)
        assertThat(after.page(1)!!.texts).hasSize(1)
        assertThat(after.page(1)!!.shapes).hasSize(1)
        assertThat(change.revert(after)).isEqualTo(document)
    }

    @Test
    fun `schowek z obiektami i dograne pliki zdjec`() {
        val picked = SelectionChanges.picked(document.page(0)!!, emptySet(), setOf("z", "p"))
        val kept = StrokeClipboard.put(picked)!!

        assertThat(StrokeClipboard.clip.value.size).isEqualTo(2)
        // Okno rysunku w notatce tekstowej zna tylko kreski - tu ich nie ma.
        assertThat(StrokeClipboard.strokes.value).isEmpty()

        val bytes = byteArrayOf(1, 2, 3)
        StrokeClipboard.addImageData(kept, mapOf("zdjecie.png" to bytes))
        assertThat(StrokeClipboard.clip.value.imageData["zdjecie.png"]).isEqualTo(bytes)

        // Pliki do schowka, który już się zmienił, nie trafiają.
        StrokeClipboard.put(listOf(first))
        StrokeClipboard.addImageData(kept, mapOf("inne.png" to bytes))
        assertThat(StrokeClipboard.clip.value.imageData).isEmpty()
        assertThat(StrokeClipboard.clip.value.onlyStrokes).isTrue()

        // Pusty nie czyści schowka.
        assertThat(StrokeClipboard.put(Clip())).isNull()
        assertThat(StrokeClipboard.strokes.value).containsExactly(first)
    }

    @Test
    fun `nazwa i typ wklejonego zdjecia`() {
        assertThat(PastedImage.name("zdjecie-1.png", 2, now = 7L)).isEqualTo("zdjecie-7-2.png")
        assertThat(PastedImage.name("assets/a.JPEG", 0, now = 7L)).isEqualTo("zdjecie-7-0.jpeg")
        assertThat(PastedImage.name("bez-rozszerzenia", 0, now = 7L)).isEqualTo("zdjecie-7-0.jpg")
        assertThat(PastedImage.mime("a.png")).isEqualTo("image/png")
        assertThat(PastedImage.mime("a.webp")).isEqualTo("image/webp")
        assertThat(PastedImage.mime("a.jpg")).isEqualTo("image/jpeg")
    }
}
