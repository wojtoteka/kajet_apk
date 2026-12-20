package wojtoteka.ovh.kajet.editor

import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.MindEdge
import wojtoteka.ovh.kajet.core.model.MindMapContent
import wojtoteka.ovh.kajet.core.model.MindNode
import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import wojtoteka.ovh.kajet.core.model.TextContent

sealed interface Change {
    fun applyTo(document: NoteDocument): NoteDocument
    fun revert(document: NoteDocument): NoteDocument
}

data class StrokeChange(
    val page: Int,
    val removed: List<Pair<Int, InkStroke>> = emptyList(),
    val added: List<InkStroke> = emptyList(),
) : Change {

    override fun applyTo(document: NoteDocument): NoteDocument =
        document.withPage(page) { sheet ->
            val goneIds = removed.map { it.second.id }.toSet()
            val kept = if (goneIds.isEmpty()) {
                sheet.strokes
            } else {
                sheet.strokes.filterNot { it.id in goneIds }
            }
            sheet.copy(strokes = kept + added)
        }

    override fun revert(document: NoteDocument): NoteDocument =
        document.withPage(page) { sheet ->
            val addedIds = added.map { it.id }.toSet()
            val withoutAdded = if (addedIds.isEmpty()) {
                sheet.strokes.toMutableList()
            } else {
                sheet.strokes.filterNot { it.id in addedIds }.toMutableList()
            }
            for ((position, stroke) in removed.sortedBy { it.first }) {
                withoutAdded.add(position.coerceIn(0, withoutAdded.size), stroke)
            }
            sheet.copy(strokes = withoutAdded)
        }
}

/**
 * Kilka zmian, które cofają się jednym krokiem. Zaznaczenie przeciągnięte na
 * sąsiednią stronę to przesunięcie na starej stronie i przeprowadzka na nową -
 * a dla człowieka jeden ruch ręką, więc i jedno „Cofnij".
 */
data class CompoundChange(val steps: List<Change>) : Change {

    override fun applyTo(document: NoteDocument): NoteDocument =
        steps.fold(document) { current, step -> step.applyTo(current) }

    override fun revert(document: NoteDocument): NoteDocument =
        steps.asReversed().fold(document) { current, step -> step.revert(current) }
}

/**
 * Pola tekstowe na kartce. [typedIn] to pole, w którym się właśnie pisze:
 * pisanie bez przerwy w jednym polu składa się w jeden krok cofania.
 */
data class FieldChange(
    val page: Int,
    val before: List<TextBoxElement>,
    val after: List<TextBoxElement>,
    val typedIn: String? = null,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: List<TextBoxElement>, to: List<TextBoxElement>) =
        document.withPage(page) {
            val texts = Patch.list(it.texts, from, to, TextBoxElement.serializer(), { box -> box.id }) { old, new, now, merged ->
                merged.copy(text = Patch.text(now.text, old.text, new.text))
            }
            it.copy(texts = texts)
        }

    fun mergedWith(next: Change): FieldChange? =
        if (next is FieldChange && typedIn != null && next.typedIn == typedIn &&
            next.page == page && next.before == after
        ) {
            copy(after = next.after)
        } else {
            null
        }
}

data class ImageChange(
    val page: Int,
    val before: List<ImageElement>,
    val after: List<ImageElement>,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: List<ImageElement>, to: List<ImageElement>) =
        document.withPage(page) {
            it.copy(images = Patch.list(it.images, from, to, ImageElement.serializer(), { image -> image.id }))
        }
}

data class ShapeChange(
    val page: Int,
    val before: List<ShapeElement>,
    val after: List<ShapeElement>,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: List<ShapeElement>, to: List<ShapeElement>) =
        document.withPage(page) {
            it.copy(shapes = Patch.list(it.shapes, from, to, ShapeElement.serializer(), { shape -> shape.id }))
        }
}

data class PageChange(
    val before: List<NotePage>,
    val after: List<NotePage>,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: List<NotePage>, to: List<NotePage>): NoteDocument {
        val pages = document.handwriting?.pages ?: return document
        return document.withPages(Patch.list(pages, from, to, NotePage.serializer(), { it.id }))
    }
}

/**
 * Ustawienia kartki: tło i tryb stron. Przejście na jedną długą stronę skleja
 * wszystkie kartki, więc bez tego kroku nie dało się z niego wrócić.
 */
data class SheetChange(
    val before: HandwritingContent,
    val after: HandwritingContent,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: HandwritingContent, to: HandwritingContent): NoteDocument {
        val current = document.handwriting ?: return document
        return document.copy(
            handwriting = current.copy(
                pageMode = if (from.pageMode == to.pageMode) current.pageMode else to.pageMode,
                background = if (from.background == to.background) current.background else to.background,
                pages = Patch.list(current.pages, from.pages, to.pages, NotePage.serializer(), { it.id }),
            ),
        )
    }
}

/**
 * Zmiana treści notatki tekstowej: zapis przed i po.
 *
 * Pisanie bez przerwy składa się w jeden krok (patrz [ChangeHistory.record]),
 * więc „Cofnij" zabiera ostatnio napisany kawałek, a nie pojedynczą literę -
 * tak samo jak Ctrl+Z w Wordzie.
 */
data class TextChange(
    val before: String,
    val after: String,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: String, to: String) =
        document.withMarkdown(Patch.text(document.text?.markdown.orEmpty(), from, to))

    fun mergedWith(next: Change): TextChange? =
        if (next is TextChange && next.before == after) TextChange(before, next.after) else null
}

private fun NoteDocument.withMarkdown(markdown: String): NoteDocument =
    copy(text = (text ?: TextContent()).copy(markdown = markdown))

/** Zmiana mapy myśli. [typedIn] - węzeł, w którym się pisze, jak w [FieldChange]. */
data class MapChange(
    val before: MindMapContent,
    val after: MindMapContent,
    val typedIn: String? = null,
) : Change {
    override fun applyTo(document: NoteDocument) = moved(document, before, after)
    override fun revert(document: NoteDocument) = moved(document, after, before)

    private fun moved(document: NoteDocument, from: MindMapContent, to: MindMapContent): NoteDocument {
        val current = document.mindMap ?: MindMapContent()
        val nodes = Patch.list(current.nodes, from.nodes, to.nodes, MindNode.serializer(), { it.id }) { old, new, now, merged ->
            merged.copy(text = Patch.text(now.text, old.text, new.text))
        }
        val edges = Patch.list(current.edges, from.edges, to.edges, MindEdge.serializer(), { it.id })
        // Linia do węzła, którego już nie ma, zostałaby w pliku na zawsze.
        val ids = nodes.mapTo(HashSet()) { it.id }
        return document.copy(
            mindMap = current.copy(nodes = nodes, edges = edges.filter { it.fromId in ids && it.toId in ids }),
        )
    }

    fun mergedWith(next: Change): MapChange? =
        if (next is MapChange && typedIn != null && next.typedIn == typedIn && next.before == after) {
            copy(after = next.after)
        } else {
            null
        }
}

class ChangeHistory(private val maxSteps: Int = 120) {

    private val back = ArrayDeque<Change>()
    private val forward = ArrayDeque<Change>()

    val canUndo: Boolean get() = back.isNotEmpty()
    val canRedo: Boolean get() = forward.isNotEmpty()

    private var lastRecordAt = 0L
    private var lastMergeable = false

    /**
     * [mergeable] - zmiana z pisania. Pisanie bez dłuższej przerwy dokłada się
     * do poprzedniego kroku pisania; polecenie z paska (pogrubienie, lista)
     * zostaje zawsze osobnym krokiem.
     */
    fun record(change: Change, mergeable: Boolean = false) {
        val now = System.currentTimeMillis()
        val recent = now - lastRecordAt <= MERGE_WINDOW_MS
        val merged = when (val last = back.lastOrNull()) {
            is ShapeChange -> if (recent) last.mergedWith(change) else null
            is TextChange -> if (recent && mergeable && lastMergeable) last.mergedWith(change) else null
            is FieldChange -> if (recent && mergeable && lastMergeable) last.mergedWith(change) else null
            is MapChange -> if (recent && mergeable && lastMergeable) last.mergedWith(change) else null
            else -> null
        }
        lastRecordAt = now
        lastMergeable = mergeable

        if (merged != null) {
            back.removeLast()
            back.addLast(merged)
        } else {
            back.addLast(change)
        }
        while (back.size > maxSteps) back.removeFirst()
        forward.clear()
    }

    /**
     * Zmiana, która wynika z poprzedniej (nowa strona pod dopisaną kreską),
     * cofa się razem z nią, a nie osobnym krokiem.
     */
    fun extend(change: Change) {
        val last = back.removeLastOrNull()
        if (last == null) {
            record(change)
            return
        }
        back.addLast(CompoundChange(listOf(last, change)))
        lastRecordAt = 0L
        forward.clear()
    }

    fun undo(document: NoteDocument): NoteDocument? {
        // Pisanie po cofnięciu to nowy krok, a nie ciąg dalszy starego.
        lastRecordAt = 0L
        val change = back.removeLastOrNull() ?: return null
        forward.addLast(change)
        return change.revert(document)
    }

    fun redo(document: NoteDocument): NoteDocument? {
        lastRecordAt = 0L
        val change = forward.removeLastOrNull() ?: return null
        back.addLast(change)
        return change.applyTo(document)
    }

    fun clear() {
        back.clear()
        forward.clear()
    }

    companion object {
        /**
         * Przez tyle od poprzedniego kroku poprawki tego samego kształtu
         * dokładają się do niego zamiast zakładać nowy. Suwak grubości
         * wysyła kilkadziesiąt zmian na sekundę i bez tego jedno pociągnięcie
         * suwaka wypchnęłoby z historii całą wcześniejszą pracę.
         */
        const val MERGE_WINDOW_MS = 1200L
    }
}

/**
 * Dwie zmiany tego samego kształtu pod rząd składają się w jedną, o ile żadna
 * nic nie dokłada ani nie kasuje - dopisanie kształtu zostaje osobnym krokiem,
 * bo cofnięcie „przesunięcia" nie może kasować całego kształtu.
 */
private fun ShapeChange.mergedWith(next: Change): ShapeChange? {
    if (next !is ShapeChange) return null
    if (next.page != page) return null
    if (next.before != after) return null
    if (before.size != after.size || next.before.size != next.after.size) return null
    return ShapeChange(page, before, next.after)
}

// Pomocnicze przekształcenia dokumentu

fun NoteDocument.withPage(index: Int, change: (NotePage) -> NotePage): NoteDocument {
    val handwriting = handwriting ?: return this
    if (index !in handwriting.pages.indices) return this
    val pages = handwriting.pages.toMutableList()
    pages[index] = change(pages[index])
    return copy(handwriting = handwriting.copy(pages = pages))
}

fun NoteDocument.withPages(pages: List<NotePage>): NoteDocument {
    val handwriting = handwriting ?: return this
    return copy(handwriting = handwriting.copy(pages = pages))
}

fun NoteDocument.page(index: Int): NotePage? = handwriting?.pages?.getOrNull(index)
