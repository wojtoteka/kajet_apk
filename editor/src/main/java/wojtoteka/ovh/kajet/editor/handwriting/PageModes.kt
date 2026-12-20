package wojtoteka.ovh.kajet.editor.handwriting

import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.PageMode
import wojtoteka.ovh.kajet.ink.ShapeGeometry
import kotlin.math.ceil

/*
  Przejście między osobnymi kartkami a jedną długą stroną.

  W jedną stronę kartki sklejały się od zawsze, ale powrót zmieniał samą nazwę
  trybu: zostawała jedna kartka długa na kilka ekranów, a każda następna rosła
  do tej samej długości. Teraz powrót tnie ją z powrotem na kartki.
*/
internal object PageModes {

    fun switched(content: HandwritingContent, mode: PageMode, newId: () -> String): HandwritingContent = when {
        content.pageMode == mode -> content
        mode == PageMode.SCROLL -> content.copy(pageMode = mode, pages = listOf(joined(content.pages)))
        else -> content.copy(pageMode = mode, pages = content.pages.flatMap { split(it, newId) })
    }

    private fun joined(pages: List<NotePage>): NotePage {
        if (pages.size == 1) return pages.first()
        var top = 0f
        val moved = pages.map { page -> page.movedBy(top).also { top += page.height } }
        return pages.first().copy(
            height = top,
            strokes = moved.flatMap { it.strokes },
            texts = moved.flatMap { it.texts },
            images = moved.flatMap { it.images },
            shapes = moved.flatMap { it.shapes },
            recognized = emptyList(),
        )
    }

    /**
     * Kartki o zwykłej wysokości. Rzecz idzie na tę, na której leży jej środek -
     * cięcie kreski w połowie zepsułoby pismo stojące na samej granicy. Puste
     * kartki z końca odpadają.
     */
    private fun split(page: NotePage, newId: () -> String): List<NotePage> {
        val sheet = NotePage.A4_HEIGHT * (page.width / NotePage.A4_WIDTH)
        val count = ceil(page.height / sheet - 0.01f).toInt().coerceAtLeast(1)
        if (count == 1) return listOf(page)

        fun at(middle: Float) = (middle / sheet).toInt().coerceIn(0, count - 1)
        val strokes = page.strokes.groupBy { stroke -> stroke.bounds().let { at((it.top + it.bottom) / 2f) } }
        val shapes = page.shapes.groupBy { shape -> ShapeGeometry.bounds(shape).let { at((it.top + it.bottom) / 2f) } }
        val texts = page.texts.groupBy { at(it.y + it.height / 2f) }
        val images = page.images.groupBy { at(it.y + it.height / 2f) }
        val last = listOf(strokes, shapes, texts, images).maxOf { group -> group.keys.maxOrNull() ?: 0 }

        return (0..last).map { index ->
            page.copy(
                id = if (index == 0) page.id else newId(),
                height = sheet,
                strokes = strokes[index].orEmpty(),
                shapes = shapes[index].orEmpty(),
                texts = texts[index].orEmpty(),
                images = images[index].orEmpty(),
                recognized = emptyList(),
            ).movedBy(-index * sheet)
        }
    }

    private fun NotePage.movedBy(dy: Float): NotePage = if (dy == 0f) {
        this
    } else {
        copy(
            strokes = strokes.map { it.translated(0f, dy) },
            texts = texts.map { it.copy(y = it.y + dy) },
            images = images.map { it.copy(y = it.y + dy) },
            shapes = shapes.map { it.movedBy(0f, dy) },
        )
    }
}
