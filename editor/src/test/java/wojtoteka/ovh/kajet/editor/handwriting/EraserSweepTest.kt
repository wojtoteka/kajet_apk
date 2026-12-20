package wojtoteka.ovh.kajet.editor.handwriting

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.InkTool
import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.NoteKind
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.PageBackground
import wojtoteka.ovh.kajet.core.model.PageMode
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import wojtoteka.ovh.kajet.editor.StrokeChange
import wojtoteka.ovh.kajet.editor.page
import wojtoteka.ovh.kajet.ink.Strokes

/** Cofanie gumki i przechodzenie między kartkami a jedną długą stroną. */
class EraserSweepTest {

    private fun line(id: String, y: Float, from: Float = 0f, to: Float = 200f) = InkStroke(
        id = id,
        tool = InkTool.entries.first(),
        color = 1,
        size = 2f,
        points = (0..40).flatMap { i ->
            listOf(from + (to - from) * i / 40f, y, i * 10f, 0.5f, 0f, 0f)
        },
    )

    private fun note(pages: List<NotePage>, mode: PageMode = PageMode.A4) = NoteDocument(
        id = "n",
        kind = NoteKind.HANDWRITTEN,
        title = "",
        createdAt = 0L,
        updatedAt = 0L,
        handwriting = HandwritingContent(mode, PageBackground.LINED, pages),
    )

    @Test
    fun `cofnieta gumka oddaje same cale kreski, bez strzepow`() {
        val strokes = listOf(line("a", 10f), line("b", 12f), line("c", 100f))
        var doc = note(listOf(NotePage("p", strokes = strokes)))
        val sweep = EraserSweep(0, strokes)

        // Gumka jedzie w prawo i tnie te same kreski wiele razy pod rząd.
        for (step in 0..10) {
            val now = doc.page(0)!!.strokes
            val hit = now.withIndex().filter { Strokes.hitsCircle(it.value, 40f + step * 8f, 11f, 6f) }
            val pieces = hit.flatMap { Strokes.cutFragment(it.value, 40f + step * 8f, 11f, 6f) }
            doc = StrokeChange(0, hit.map { it.index to it.value }, pieces).applyTo(doc)
            sweep.cut(hit.map { it.value }, pieces)
        }
        val erased = doc.page(0)!!.strokes
        assertThat(erased.map { it.id }).containsNoneOf("a", "b")

        val change = sweep.change()!!
        val undone = change.revert(doc)
        assertThat(undone.page(0)!!.strokes.map { it.id }).containsExactly("a", "b", "c").inOrder()
        assertThat(change.applyTo(undone).page(0)!!.strokes.map { it.id }.toSet())
            .isEqualTo(erased.map { it.id }.toSet())
    }

    @Test
    fun `gumka, ktora nic nie starla, nie jest krokiem`() {
        assertThat(EraserSweep(0, listOf(line("a", 10f))).change()).isNull()
    }

    private fun box(id: String, y: Float) =
        TextBoxElement(id = id, x = 10f, y = y, width = 100f, height = 40f, text = id, color = 1)

    @Test
    fun `jedna dluga strona wraca na te same kartki`() {
        var number = 0
        val newId = { "nowa${number++}" }
        val pages = listOf(
            NotePage("p1", strokes = listOf(line("a", 800f)), texts = listOf(box("t1", 20f))),
            NotePage("p2", texts = listOf(box("t2", 700f))),
            NotePage("p3", strokes = listOf(line("c", 5f))),
        )
        val start = HandwritingContent(PageMode.A4, PageBackground.GRID, pages)

        val long = PageModes.switched(start, PageMode.SCROLL, newId)
        assertThat(long.pages).hasSize(1)
        assertThat(long.pages[0].height).isEqualTo(NotePage.A4_HEIGHT * 3)

        val back = PageModes.switched(long, PageMode.A4, newId)
        assertThat(back.pages.map { it.height }.toSet()).containsExactly(NotePage.A4_HEIGHT)
        assertThat(back.pages.map { page -> page.strokes.map { it.id } + page.texts.map { it.id } })
            .containsExactly(listOf("a", "t1"), listOf("t2"), listOf("c")).inOrder()
        assertThat(back.pages[2].strokes[0].y(0)).isWithin(0.01f).of(5f)
        assertThat(back.pages[1].texts[0].y).isWithin(0.01f).of(700f)
        assertThat(back.pages.map { it.id }.toSet()).hasSize(3)
    }

    @Test
    fun `puste kartki z konca dlugiej strony odpadaja, a pusta notatka zostaje`() {
        val long = HandwritingContent(
            PageMode.SCROLL,
            PageBackground.LINED,
            listOf(NotePage("p", height = NotePage.A4_HEIGHT * 5, texts = listOf(box("t", 900f)))),
        )
        assertThat(PageModes.switched(long, PageMode.A4) { "x" }.pages).hasSize(2)

        val empty = long.copy(pages = listOf(NotePage("p", height = NotePage.A4_HEIGHT * 5)))
        assertThat(PageModes.switched(empty, PageMode.A4) { "x" }.pages).hasSize(1)
    }
}
