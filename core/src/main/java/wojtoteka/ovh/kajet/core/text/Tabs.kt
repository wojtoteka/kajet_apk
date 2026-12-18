package wojtoteka.ovh.kajet.core.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.em

/** Ile spacji zajmuje na ekranie jeden tabulator. */
const val TAB_WIDTH = 4

/**
 * Spacja, która zajmuje miejsce także na końcu wiersza. Ma szerokość zwykłej
 * spacji, ale Android jej nie chowa za prawą krawędzią.
 */
internal const val SOLID_SPACE = '\u00A0'

/** Znak bez szerokości, za którym wolno złamać wiersz. Na ekranie go nie widać. */
internal const val BREAK_HERE = '\u200B'

/**
 * Wygląd znaku [BREAK_HERE]. Plex Mono i Archivo go nie mają, więc Android
 * bierze go z czcionki systemowej - i zostaje przy niej także dla następnej
 * twardej spacji, bo ta „przykleja się" do czcionki poprzedniego znaku. Spacje
 * wychodziły przez to węższe niż zwykłe, a w kodzie rozjeżdżały się wcięcia.
 * Własny rozmiar odcina znak łamania od sąsiadów: każda spacja dobiera
 * czcionkę od nowa, a obca czcionka w rozmiarze okruszka nie podnosi wiersza.
 */
internal val BREAK_STYLE = SpanStyle(fontSize = 0.01.em)

/**
 * Tabulator i spacje w polu do pisania.
 *
 * Klawisz Tab wpisuje do pola prawdziwy znak tabulacji, tylko że Android
 * rysuje go co 20 pikseli - na tablecie to tyle, co zwykła spacja. W treści
 * zostaje znak tabulacji (w pliku, w chmurze, po skopiowaniu), a na ekranie
 * zajmuje miejsce [TAB_WIDTH] spacji.
 *
 * [columns] - tabulator dociąga do najbliższej wielokrotności [TAB_WIDTH]
 * znaków w wierszu, jak w edytorach kodu. Ma to sens tylko przy czcionce
 * o stałej szerokości; w zwykłym tekście każdy tabulator ma tę samą szerokość.
 *
 * [wrapSpaces] - spacje przechodzą do następnego wiersza tak jak litery.
 * Android zostawia spacje z końca wiersza „wiszące" za prawą krawędzią: nie
 * zajmują miejsca i nie łamią wiersza. Spacja wciskana raz za razem na końcu
 * wiersza nie robiła więc na ekranie nic - kursor stał przy krawędzi,
 * a spacje piętrzyły się w jednym miejscu, aż do pierwszej litery albo Entera.
 * Dlatego na ekranie pierwsza spacja z ciągu zostaje zwykła (wiersz łamie się
 * między słowami dokładnie tak jak dotąd), a każda następna to [SOLID_SPACE]
 * z [BREAK_HERE] za nią: zajmuje miejsce i wolno za nią złamać wiersz. Tak
 * samo spacje, którymi rysuje się tabulator. W treści zostają zwykłe spacje.
 *
 * Kursor przeskakuje tabulator w całości, a stuknięcie w jego środek stawia
 * kursor po bliższej stronie.
 */
data class TabStops(
    private val inner: VisualTransformation = VisualTransformation.None,
    private val columns: Boolean = false,
    private val wrapSpaces: Boolean = false,
) : VisualTransformation {

    override fun filter(text: AnnotatedString): TransformedText {
        val before = inner.filter(text)
        val shown = before.text
        // Pojedyncza spacja między słowami wygląda tak samo z [wrapSpaces] i bez.
        val spaces = wrapSpaces && "  " in shown.text
        if ('\t' !in shown.text && !spaces) return before

        // starts[i] - gdzie na ekranie zaczyna się i-ty znak; ostatni wpis to długość całości.
        val starts = IntArray(shown.length + 1)
        val out = StringBuilder(shown.length + 16)
        val breaks = ArrayList<Int>()
        var column = 0
        var afterSpace = false
        fun space() {
            if (wrapSpaces && afterSpace) {
                out.append(SOLID_SPACE)
                breaks += out.length
                out.append(BREAK_HERE)
            } else {
                out.append(' ')
            }
            afterSpace = true
        }
        for ((index, sign) in shown.text.withIndex()) {
            starts[index] = out.length
            when (sign) {
                '\t' -> {
                    val width = if (columns) TAB_WIDTH - column % TAB_WIDTH else TAB_WIDTH
                    repeat(width) { space() }
                    column += width
                }
                ' ' -> {
                    space()
                    column++
                }
                '\n' -> {
                    out.append(sign)
                    column = 0
                    afterSpace = false
                }
                else -> {
                    out.append(sign)
                    column++
                    afterSpace = false
                }
            }
        }
        starts[shown.length] = out.length
        val sources = sourcesOf(starts, out)

        val builder = AnnotatedString.Builder(out.toString())
        for (range in shown.spanStyles) {
            builder.addStyle(range.item, starts[range.start], starts[range.end])
        }
        for (range in shown.paragraphStyles) {
            builder.addStyle(range.item, starts[range.start], starts[range.end])
        }
        for (range in shown.getStringAnnotations(0, shown.length)) {
            builder.addStringAnnotation(range.tag, range.item, starts[range.start], starts[range.end])
        }
        for (at in breaks) builder.addStyle(BREAK_STYLE, at, at + 1)

        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                starts[before.offsetMapping.originalToTransformed(offset).coerceIn(0, shown.length)]

            override fun transformedToOriginal(offset: Int): Int =
                before.offsetMapping.transformedToOriginal(sources[offset.coerceIn(0, out.length)])
        }
        return TransformedText(builder.toAnnotatedString(), mapping)
    }
}

/**
 * Który znak stoi pod każdym miejscem na ekranie. W środku tabulatora - bliższa
 * krawędź, liczona w tym, co widać: [BREAK_HERE] nie ma szerokości, więc
 * miejsce tuż przed nim to na ekranie to samo, co tuż za nim.
 */
private fun sourcesOf(starts: IntArray, out: CharSequence): IntArray {
    val sources = IntArray(out.length + 1)
    for (index in 0 until starts.lastIndex) {
        val from = starts[index]
        val to = starts[index + 1]
        var width = 0
        for (at in from until to) if (out[at] != BREAK_HERE) width++
        var passed = 0
        for (at in from until to) {
            sources[at] = if (passed * 2 <= width) index else index + 1
            if (out[at] != BREAK_HERE) passed++
        }
    }
    sources[out.length] = starts.lastIndex
    return sources
}
