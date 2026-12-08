package wojtoteka.ovh.kajet.editor.text

import androidx.compose.ui.text.input.TextFieldValue
import wojtoteka.ovh.kajet.core.model.ImageLines

/**
 * Licznik słów i znaków na górnym pasku notatki tekstowej.
 *
 * Liczy to, co człowiek widzi i napisał, a nie zapis: bez gwiazdek
 * pogrubienia, znaczników barwy i ułożenia, kratek nagłówka, znaków list
 * i kwadracików zadań, płotów kodu, kresek tabelki i zdjęć. Z odnośnika
 * liczy się sam opis. Kod i wzór liczą się tak, jak są napisane.
 *
 * Znaki liczą się ze spacjami, bez końców wierszy. Słowo to ciąg bez
 * odstępu, w którym jest choć jedna litera albo cyfra - sam myślnik
 * słowem nie jest.
 */
object TextCount {

    data class Count(val words: Int, val chars: Int)

    private val tableRow = Regex("""^\s*\|.*\|\s*$""")
    private val tableRule = Regex("""^\s*\|[\s|:-]*-[\s|:-]*\|\s*$""")
    private val photo = Regex("""!\[[^\]\n]*]\([^)\n]*\)""")

    /** Cała notatka, z zapisu markdown. */
    fun of(markdown: String): Count = count(markdown, 0, markdown.length)

    /**
     * Zaznaczony kawałek pola, w którym stoi kursor; null, gdy nic nie jest
     * zaznaczone. Pole ma treść w zapisie, zaznaczenie w miarach zapisu.
     * [code] - pole bloku kodu albo wzoru: tam nie ma znaczników, wszystko
     * jest treścią.
     */
    fun selection(field: TextFieldValue, code: Boolean = false): Count? {
        if (field.selection.collapsed) return null
        val from = field.selection.min.coerceIn(0, field.text.length)
        val to = field.selection.max.coerceIn(from, field.text.length)
        if (code) {
            val tally = Tally()
            field.text.substring(from, to).split('\n').forEach(tally::add)
            return tally.count()
        }
        return count(field.text, from, to)
    }

    private fun count(markdown: String, from: Int, to: Int): Count {
        val layout = TextLayout.of(markdown)
        val plain = layout.plain
        val start = layout.parsed.plainOffset(from)
        val end = layout.parsed.plainOffset(to)
        val tally = Tally()

        for (line in layout.lines) {
            if (line.start >= end) break
            if (line.end <= start) continue
            if (line.kind == LineKind.FENCE || line.kind == LineKind.RULE) continue
            val a = maxOf(line.contentStart, start)
            val b = minOf(line.contentEnd, end)
            if (a >= b) continue

            if (line.kind == LineKind.CODE || line.kind == LineKind.FORMULA) {
                tally.add(plain.substring(a, b))
                continue
            }

            val content = plain.substring(line.contentStart, line.contentEnd)
            if (ImageLines.read(content) != null) continue
            val table = tableRow.matches(content)
            if (table && tableRule.matches(content)) continue
            val photos = photo.findAll(content).map { it.range }.toList()

            // Kawałek tekstu kończy się na zdjęciu i na kresce tabelki, żeby
            // słowa z dwóch komórek nie zrosły się w jedno.
            val piece = StringBuilder()
            fun close() {
                tally.add(if (table) piece.trim() else piece)
                piece.clear()
            }
            for (i in a until b) {
                val at = i - line.contentStart
                if (photos.any { at in it } || (table && plain[i] == '|')) {
                    close()
                } else if (layout.isVisible(i)) {
                    piece.append(plain[i])
                }
            }
            close()
        }
        return tally.count()
    }

    private class Tally {
        var words = 0
        var chars = 0

        fun add(text: CharSequence) {
            var inWord = false
            var wordHasContent = false
            var i = 0
            while (i < text.length) {
                val point = Character.codePointAt(text, i)
                i += Character.charCount(point)
                // Niewidoczne znaki (spacja zerowej szerokości przed płotem
                // w kodzie, znaki kierunku pisma) to nie treść.
                if (point == '\n'.code || Character.getType(point) == Character.FORMAT.toInt()) continue
                chars++
                if (Character.isWhitespace(point) || point == ' '.code) {
                    if (inWord && wordHasContent) words++
                    inWord = false
                    wordHasContent = false
                } else {
                    inWord = true
                    if (Character.isLetterOrDigit(point)) wordHasContent = true
                }
            }
            if (inWord && wordHasContent) words++
        }

        fun count() = Count(words, chars)
    }
}
