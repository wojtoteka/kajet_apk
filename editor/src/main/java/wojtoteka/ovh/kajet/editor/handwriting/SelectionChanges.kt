package wojtoteka.ovh.kajet.editor.handwriting

import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.editor.Change
import wojtoteka.ovh.kajet.editor.CompoundChange
import wojtoteka.ovh.kajet.editor.FieldChange
import wojtoteka.ovh.kajet.editor.ImageChange
import wojtoteka.ovh.kajet.editor.ShapeChange
import wojtoteka.ovh.kajet.editor.StrokeChange
import wojtoteka.ovh.kajet.editor.withPage

/*
  Zmiany dokumentu dla zaznaczenia lassem: przesunięcie, zdjęcie ze strony
  i położenie na stronie. Zaznaczenie to kreski (po id) i zdjęcia, pola
  tekstowe i kształty (też po id) - wszystko na jednej stronie.

  Każda czynność, ile by rodzajów rzeczy nie ruszyła, jest jedną zmianą,
  więc „Cofnij" zabiera ją w całości. Czysta logika, bez modelu widoku -
  stąd testy bez urządzenia.
*/
internal object SelectionChanges {

    /** Zaznaczenie wzięte z kartki tak, jak na niej leży. */
    fun picked(sheet: NotePage, strokeIds: Set<String>, objects: Set<String>, from: String? = null): Clip =
        Clip(
            strokes = sheet.strokes.filter { it.id in strokeIds },
            images = sheet.images.filter { it.id in objects },
            texts = sheet.texts.filter { it.id in objects },
            shapes = sheet.shapes.filter { it.id in objects },
            imagesFrom = from,
        )

    /** Przesunięcie zaznaczenia o ([dx], [dy]) na stronie [page]; null - nie ma czego ruszyć. */
    fun shift(
        page: Int,
        sheet: NotePage,
        strokeIds: Set<String>,
        objects: Set<String>,
        dx: Float,
        dy: Float,
    ): Change? {
        val steps = ArrayList<Change>()
        val positions = sheet.strokes.withIndex()
            .filter { it.value.id in strokeIds }
            .map { it.index to it.value }
        if (positions.isNotEmpty()) {
            steps += StrokeChange(page, positions, positions.map { it.second.translated(dx, dy) })
        }
        if (sheet.images.any { it.id in objects }) {
            steps += ImageChange(
                page,
                sheet.images,
                sheet.images.map { if (it.id in objects) it.copy(x = it.x + dx, y = it.y + dy) else it },
            )
        }
        if (sheet.texts.any { it.id in objects }) {
            steps += FieldChange(
                page,
                sheet.texts,
                sheet.texts.map { if (it.id in objects) it.copy(x = it.x + dx, y = it.y + dy) else it },
            )
        }
        if (sheet.shapes.any { it.id in objects }) {
            steps += ShapeChange(
                page,
                sheet.shapes,
                sheet.shapes.map { if (it.id in objects) it.copy(x = it.x + dx, y = it.y + dy) else it },
            )
        }
        return steps.combined()
    }

    /** Zdjęcie zaznaczenia ze strony [page]; null - nie ma czego zdjąć. */
    fun removal(page: Int, sheet: NotePage, strokeIds: Set<String>, objects: Set<String>): Change? {
        val steps = ArrayList<Change>()
        val removed = sheet.strokes.withIndex()
            .filter { it.value.id in strokeIds }
            .map { it.index to it.value }
        if (removed.isNotEmpty()) steps += StrokeChange(page, removed = removed)
        if (sheet.images.any { it.id in objects }) {
            steps += ImageChange(page, sheet.images, sheet.images.filterNot { it.id in objects })
        }
        if (sheet.texts.any { it.id in objects }) {
            steps += FieldChange(page, sheet.texts, sheet.texts.filterNot { it.id in objects })
        }
        if (sheet.shapes.any { it.id in objects }) {
            steps += ShapeChange(page, sheet.shapes, sheet.shapes.filterNot { it.id in objects })
        }
        return steps.combined()
    }

    /** Położenie [items] na stronie [page] - na wierzch tego, co już tam leży. */
    fun arrival(page: Int, sheet: NotePage, items: Clip): Change? {
        val steps = ArrayList<Change>()
        if (items.strokes.isNotEmpty()) steps += StrokeChange(page, added = items.strokes)
        if (items.images.isNotEmpty()) steps += ImageChange(page, sheet.images, sheet.images + items.images)
        if (items.texts.isNotEmpty()) steps += FieldChange(page, sheet.texts, sheet.texts + items.texts)
        if (items.shapes.isNotEmpty()) steps += ShapeChange(page, sheet.shapes, sheet.shapes + items.shapes)
        return steps.combined()
    }

    /**
     * Przeprowadzka zaznaczenia ze strony [from] na [to], przesuniętego
     * o ([dx], [dy]) do układu nowej strony. Jedna zmiana; null, gdy nie ma
     * czego przenieść.
     */
    fun move(
        document: NoteDocument,
        from: Int,
        to: Int,
        strokeIds: Set<String>,
        objects: Set<String>,
        dx: Float,
        dy: Float,
    ): Change? {
        val pages = document.handwriting?.pages ?: return null
        val sheet = pages.getOrNull(from) ?: return null
        val target = pages.getOrNull(to) ?: return null
        val leaving = removal(from, sheet, strokeIds, objects) ?: return null
        val selection = picked(sheet, strokeIds, objects)
        val arriving = selection.copy(
            strokes = selection.strokes.map { it.translated(dx, dy) },
            images = selection.images.map { it.copy(x = it.x + dx, y = it.y + dy) },
            texts = selection.texts.map { it.copy(x = it.x + dx, y = it.y + dy) },
            shapes = selection.shapes.map { it.copy(x = it.x + dx, y = it.y + dy) },
        )
        val landing = arrival(to, target, arriving) ?: return leaving
        return CompoundChange(listOf(leaving, landing))
    }

    /**
     * Wykonuje zmianę tak, jak robi to ręka: przesunięte kreski zostają na
     * swoich miejscach w spisie, bo kolejność to też kolejność rysowania.
     * [StrokeChange.applyTo] dokłada je na koniec - to jest dobre dla
     * ponowienia, ale nie dla ruchu pod palcem.
     */
    fun inPlace(document: NoteDocument, change: Change): NoteDocument = when (change) {
        is CompoundChange -> change.steps.fold(document) { current, step -> inPlace(current, step) }
        is StrokeChange -> if (isMove(change)) {
            val byId = change.added.associateBy { it.id }
            document.withPage(change.page) { sheet ->
                sheet.copy(strokes = sheet.strokes.map { byId[it.id] ?: it })
            }
        } else {
            change.applyTo(document)
        }
        else -> change.applyTo(document)
    }

    private fun isMove(change: StrokeChange): Boolean =
        change.removed.isNotEmpty() &&
            change.removed.map { it.second.id }.toSet() == change.added.map { it.id }.toSet()

    private fun List<Change>.combined(): Change? = when (size) {
        0 -> null
        1 -> first()
        else -> CompoundChange(this)
    }
}

/** Plik zdjęcia wklejonego ze schowka: każde dostaje w notatce własny. */
internal object PastedImage {

    /** Nazwa z zegara, jak przy wstawianiu zdjęcia, i z numerem w paczce. */
    fun name(asset: String, index: Int, now: Long = System.currentTimeMillis()): String =
        "zdjecie-$now-$index.${extensionOf(asset)}"

    fun mime(asset: String): String = when (extensionOf(asset)) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/jpeg"
    }

    private fun extensionOf(asset: String): String =
        asset.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            .takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) }
            ?: "jpg"
}
