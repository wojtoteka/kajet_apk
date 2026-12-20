package wojtoteka.ovh.kajet.editor

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.MindEdge
import wojtoteka.ovh.kajet.core.model.MindMapContent
import wojtoteka.ovh.kajet.core.model.MindNode
import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.NoteKind
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.PageBackground
import wojtoteka.ovh.kajet.core.model.PageMode
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import wojtoteka.ovh.kajet.core.model.TextContent

/*
  „Cofnij" zabiera własną zmianę i nic więcej - także wtedy, gdy w międzyczasie
  ktoś inny (druga osoba na żywo, strona, KajetAI) dopisał coś obok.
*/
class UndoBesideOthersTest {

    private fun note(
        map: MindMapContent? = null,
        text: String? = null,
        pages: List<NotePage>? = null,
    ) = NoteDocument(
        id = "n",
        kind = NoteKind.MINDMAP,
        title = "",
        createdAt = 0L,
        updatedAt = 0L,
        mindMap = map,
        text = text?.let { TextContent(markdown = it) },
        handwriting = pages?.let { HandwritingContent(PageMode.A4, PageBackground.LINED, it) },
    )

    private fun node(id: String, text: String = id, colorId: String = "grafit") =
        MindNode(id = id, x = 0f, y = 0f, text = text, colorId = colorId)

    private fun box(id: String, text: String = "", x: Float = 0f) =
        TextBoxElement(id = id, x = x, y = 0f, width = 100f, height = 40f, text = text, color = 1)

    /** Wykonuje zmianę tak jak NoteViewModel.perform. */
    private fun ChangeHistory.perform(document: NoteDocument, change: Change, typing: Boolean = false): NoteDocument {
        record(change, typing)
        return change.applyTo(document)
    }

    // --- Mapa myśli ---

    @Test
    fun `pisanie w wezle bez przerwy cofa sie jednym krokiem i wraca`() {
        val history = ChangeHistory()
        var doc = note(MindMapContent(nodes = listOf(node("a", ""))))
        for (text in listOf("R", "Ru", "Ruch")) {
            val before = doc.mindMap!!
            val after = before.copy(nodes = before.nodes.map { it.copy(text = text) })
            doc = history.perform(doc, MapChange(before, after, typedIn = "a"), typing = true)
        }

        doc = history.undo(doc)!!
        assertThat(doc.mindMap!!.nodes.single().text).isEmpty()
        assertThat(history.canUndo).isFalse()
        doc = history.redo(doc)!!
        assertThat(doc.mindMap!!.nodes.single().text).isEqualTo("Ruch")
    }

    @Test
    fun `pisanie w dwoch wezlach to dwa kroki`() {
        val history = ChangeHistory()
        val start = MindMapContent(nodes = listOf(node("a", ""), node("b", "")))
        val first = start.copy(nodes = listOf(node("a", "x"), node("b", "")))
        val second = start.copy(nodes = listOf(node("a", "x"), node("b", "y")))
        var doc = history.perform(note(start), MapChange(start, first, "a"), typing = true)
        doc = history.perform(doc, MapChange(first, second, "b"), typing = true)

        doc = history.undo(doc)!!
        assertThat(doc.mindMap!!.nodes.map { it.text }).containsExactly("x", "").inOrder()
    }

    @Test
    fun `cofniecie koloru nie zabiera tego, co dopisal ktos inny`() {
        val history = ChangeHistory()
        val start = MindMapContent(nodes = listOf(node("a"), node("b", "stare")))
        val coloured = start.copy(nodes = listOf(node("a", colorId = "zielen"), node("b", "stare")))
        var doc = history.perform(note(start), MapChange(start, coloured))

        // Druga osoba poprawia inny węzeł, dopisuje swój i zmienia napis w „a".
        doc = doc.copy(
            mindMap = coloured.copy(
                nodes = listOf(node("a", "nowe haslo", "zielen"), node("b", "poprawione"), node("c")),
                edges = listOf(MindEdge("e", "b", "c")),
            ),
        )

        val undone = history.undo(doc)!!.mindMap!!
        assertThat(undone.nodes.map { it.id }).containsExactly("a", "b", "c").inOrder()
        assertThat(undone.nodes[0].colorId).isEqualTo("grafit")
        assertThat(undone.nodes[0].text).isEqualTo("nowe haslo")
        assertThat(undone.nodes[1].text).isEqualTo("poprawione")
        assertThat(undone.edges).hasSize(1)

        val redone = history.redo(doc.copy(mindMap = undone))!!.mindMap!!
        assertThat(redone.nodes[0].colorId).isEqualTo("zielen")
        assertThat(redone.nodes[0].text).isEqualTo("nowe haslo")
    }

    @Test
    fun `cofniecie kasowania oddaje wezel z liniami na swoje miejsce`() {
        val history = ChangeHistory()
        val start = MindMapContent(
            nodes = listOf(node("a"), node("b"), node("c")),
            edges = listOf(MindEdge("1", "a", "b"), MindEdge("2", "b", "c")),
        )
        val without = start.copy(nodes = listOf(node("a"), node("c")), edges = emptyList())
        var doc = history.perform(note(start), MapChange(start, without))
        doc = doc.copy(mindMap = without.copy(nodes = without.nodes + node("d")))

        val undone = history.undo(doc)!!.mindMap!!
        assertThat(undone.nodes.map { it.id }).containsExactly("a", "b", "c", "d").inOrder()
        assertThat(undone.edges.map { it.id }).containsExactly("1", "2").inOrder()
    }

    @Test
    fun `cofniecie dodania nie zostawia linii do niczego`() {
        val history = ChangeHistory()
        val start = MindMapContent(nodes = listOf(node("a")))
        val added = MindMapContent(listOf(node("a"), node("b")), listOf(MindEdge("1", "a", "b")))
        var doc = history.perform(note(start), MapChange(start, added))
        // Ktoś podpiął do nowego węzła swój.
        doc = doc.copy(mindMap = MindMapContent(added.nodes + node("c"), added.edges + MindEdge("2", "b", "c")))

        val undone = history.undo(doc)!!.mindMap!!
        assertThat(undone.nodes.map { it.id }).containsExactly("a", "c").inOrder()
        assertThat(undone.edges).isEmpty()
    }

    // --- Tekst ---

    @Test
    fun `cofniecie w tekscie zostawia cudzy akapit`() {
        val history = ChangeHistory()
        val doc = history.perform(note(text = "Wstęp\n\nMoje"), TextChange("Wstęp\n\nMoje", "Wstęp\n\nMoje zdanie"))
        val live = doc.copy(text = TextContent(markdown = "Wstęp\n\nMoje zdanie\n\nCudzy akapit"))

        val undone = history.undo(live)!!
        assertThat(undone.text!!.markdown).isEqualTo("Wstęp\n\nMoje\n\nCudzy akapit")
        assertThat(history.redo(undone)!!.text!!.markdown).isEqualTo("Wstęp\n\nMoje zdanie\n\nCudzy akapit")
    }

    // --- Kartka ---

    @Test
    fun `ponowione pole tekstowe wraca z tekstem`() {
        val history = ChangeHistory()
        var doc = note(pages = listOf(NotePage(id = "p")))
        doc = history.perform(doc, FieldChange(0, emptyList(), listOf(box("t"))))
        for (text in listOf("a", "ab", "abc")) {
            val before = doc.page(0)!!.texts
            doc = history.perform(doc, FieldChange(0, before, listOf(box("t", text)), typedIn = "t"), typing = true)
        }

        doc = history.undo(doc)!!
        assertThat(doc.page(0)!!.texts.single().text).isEmpty()
        doc = history.undo(doc)!!
        assertThat(doc.page(0)!!.texts).isEmpty()
        doc = history.redo(doc)!!
        doc = history.redo(doc)!!
        assertThat(doc.page(0)!!.texts.single().text).isEqualTo("abc")
    }

    @Test
    fun `cofniecie ruchu jednego pola nie rusza tekstu w drugim`() {
        val history = ChangeHistory()
        val before = listOf(box("a", "raz"), box("b", "dwa"))
        val after = listOf(box("a", "raz", x = 50f), box("b", "dwa"))
        var doc = history.perform(note(pages = listOf(NotePage("p", texts = before))), FieldChange(0, before, after))
        doc = doc.withPage(0) { it.copy(texts = listOf(after[0], box("b", "dwa i pół"))) }

        val texts = history.undo(doc)!!.page(0)!!.texts
        assertThat(texts[0].x).isEqualTo(0f)
        assertThat(texts[1].text).isEqualTo("dwa i pół")
    }

    @Test
    fun `nowa strona cofa sie razem z kreska, ktora ja dolozyla`() {
        val history = ChangeHistory()
        val start = listOf(NotePage("p1"))
        val typed = listOf(box("t", "na dole"))
        var doc = history.perform(note(pages = start), FieldChange(0, emptyList(), typed))
        val before = doc.handwriting!!.pages
        val growth = PageChange(before, before + NotePage("p2"))
        history.extend(growth)
        doc = growth.applyTo(doc)
        assertThat(doc.handwriting!!.pages).hasSize(2)

        doc = history.undo(doc)!!
        assertThat(doc.handwriting!!.pages).hasSize(1)
        assertThat(doc.page(0)!!.texts).isEmpty()
        assertThat(history.canUndo).isFalse()
    }
}
