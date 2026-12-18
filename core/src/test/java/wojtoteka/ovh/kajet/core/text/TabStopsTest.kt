package wojtoteka.ovh.kajet.core.text

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TabStopsTest {

    @Test
    fun `tekst bez tabulatora zostaje bez zmian`() {
        val result = TabStops().filter(AnnotatedString("zwykły tekst"))
        assertThat(result.text.text).isEqualTo("zwykły tekst")
        assertThat(result.offsetMapping.originalToTransformed(3)).isEqualTo(3)
    }

    @Test
    fun `tabulator zajmuje cztery spacje`() {
        val result = TabStops().filter(AnnotatedString("ab\tc"))
        assertThat(result.text.text).isEqualTo("ab    c")
        assertThat(result.offsetMapping.originalToTransformed(3)).isEqualTo(6)
        assertThat(result.offsetMapping.transformedToOriginal(6)).isEqualTo(3)
    }

    @Test
    fun `w kodzie tabulator dociaga do kolumny`() {
        val result = TabStops(columns = true).filter(AnnotatedString("ab\tc\n\td"))
        assertThat(result.text.text).isEqualTo("ab  c\n    d")
    }

    @Test
    fun `stukniecie w srodek tabulatora stawia kursor przy blizszej krawedzi`() {
        val mapping = TabStops().filter(AnnotatedString("a\tb")).offsetMapping
        assertThat(mapping.transformedToOriginal(2)).isEqualTo(1)
        assertThat(mapping.transformedToOriginal(4)).isEqualTo(2)
        assertThat(mapping.transformedToOriginal(6)).isEqualTo(3)
    }

    @Test
    fun `style przesuwaja sie razem z tekstem`() {
        val source = AnnotatedString.Builder("\tgrube").apply {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 1, 6)
        }.toAnnotatedString()
        val result = TabStops().filter(source)
        val span = result.text.spanStyles.single()
        assertThat(span.start).isEqualTo(4)
        assertThat(span.end).isEqualTo(9)
    }

    @Test
    fun `mapowanie nie wychodzi poza tekst`() {
        val source = "\t\ta\n\tb\t"
        val result = TabStops(columns = true).filter(AnnotatedString(source))
        for (offset in 0..source.length) {
            assertThat(result.offsetMapping.originalToTransformed(offset)).isIn(0..result.text.length)
        }
        for (offset in 0..result.text.length) {
            assertThat(result.offsetMapping.transformedToOriginal(offset)).isIn(0..source.length)
        }
    }

    // --- Spacje, które przechodzą do następnego wiersza ---

    private val wrapping = TabStops(wrapSpaces = true)

    @Test
    fun `pojedyncza spacja miedzy slowami zostaje zwykla spacja`() {
        val result = wrapping.filter(AnnotatedString("Ala ma kota"))
        assertThat(result.text.text).isEqualTo("Ala ma kota")
        assertThat(result.offsetMapping.originalToTransformed(4)).isEqualTo(4)
    }

    @Test
    fun `kolejne spacje zajmuja miejsce i daja sie zlamac`() {
        // Pierwsza spacja zwykła, każda następna: twarda spacja i miejsce na złamanie wiersza.
        val result = wrapping.filter(AnnotatedString("Ala   kota"))
        assertThat(result.text.text).isEqualTo("Ala $SOLID_SPACE$BREAK_HERE$SOLID_SPACE${BREAK_HERE}kota")
    }

    @Test
    fun `kursor przeskakuje spacje w calosci`() {
        val mapping = wrapping.filter(AnnotatedString("Ala   kota")).offsetMapping
        assertThat((0..10).map { mapping.originalToTransformed(it) })
            .containsExactly(0, 1, 2, 3, 4, 6, 8, 9, 10, 11, 12).inOrder()
        // Tuż za twardą spacją (przed znakiem łamania) to na ekranie to samo
        // miejsce, co za całą spacją - kursor staje za nią, a nie przed nią.
        assertThat((0..12).map { mapping.transformedToOriginal(it) })
            .containsExactly(0, 1, 2, 3, 4, 5, 5, 6, 6, 7, 8, 9, 10).inOrder()
    }

    @Test
    fun `ciag spacji zaczyna sie od nowa w kazdym wierszu`() {
        val result = wrapping.filter(AnnotatedString("a  \n  b"))
        assertThat(result.text.text).isEqualTo("a $SOLID_SPACE$BREAK_HERE\n $SOLID_SPACE${BREAK_HERE}b")
    }

    @Test
    fun `twarda spacja z klawiatury zostaje twarda`() {
        val result = wrapping.filter(AnnotatedString("w${SOLID_SPACE}domu  jest"))
        assertThat(result.text.text).isEqualTo("w${SOLID_SPACE}domu $SOLID_SPACE${BREAK_HERE}jest")
    }

    @Test
    fun `spacje tabulatora tez przechodza do nastepnego wiersza`() {
        val result = wrapping.filter(AnnotatedString("a\tb"))
        assertThat(result.text.text)
            .isEqualTo("a $SOLID_SPACE$BREAK_HERE$SOLID_SPACE$BREAK_HERE$SOLID_SPACE${BREAK_HERE}b")
        val mapping = result.offsetMapping
        assertThat(mapping.originalToTransformed(2)).isEqualTo(8)
        // Stuknięcie w tabulator: bliższa krawędź liczona w tym, co widać.
        assertThat(mapping.transformedToOriginal(2)).isEqualTo(1) // za pierwszą ćwiartką
        assertThat(mapping.transformedToOriginal(3)).isEqualTo(1) // w połowie
        assertThat(mapping.transformedToOriginal(4)).isEqualTo(1) // w połowie, za znakiem łamania
        assertThat(mapping.transformedToOriginal(5)).isEqualTo(2) // za trzecią ćwiartką
    }

    @Test
    fun `bez wrapSpaces spacje zostaja zwykle`() {
        assertThat(TabStops().filter(AnnotatedString("a  b")).text.text).isEqualTo("a  b")
        assertThat(TabStops(columns = true).filter(AnnotatedString("a \t b")).text.text).isEqualTo("a    b")
    }

    @Test
    fun `style obejmuja przeniesione spacje`() {
        val source = AnnotatedString.Builder("a  b").apply {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, 3)
        }.toAnnotatedString()
        val span = wrapping.filter(source).text.spanStyles.single { it.item != BREAK_STYLE }
        assertThat(span.start).isEqualTo(0)
        assertThat(span.end).isEqualTo(4)
    }

    @Test
    fun `znak lamania ma wlasny styl, zeby spacja nie brala obcej czcionki`() {
        val result = wrapping.filter(AnnotatedString("a   b"))
        val breaks = result.text.spanStyles.filter { it.item == BREAK_STYLE }.map { it.start until it.end }
        assertThat(breaks).containsExactly(3 until 4, 5 until 6).inOrder()
        assertThat(breaks.map { result.text.text[it.first] }).containsExactly(BREAK_HERE, BREAK_HERE)
    }

    @Test
    fun `mapowanie ze spacjami nie wychodzi poza tekst i wraca w to samo miejsce`() {
        for (source in listOf("   ", "a  \t  b\n\t c  ", " \t\t ", "x${SOLID_SPACE}  ${BREAK_HERE}y  ")) {
            for (transformation in listOf(wrapping, TabStops(columns = true, wrapSpaces = true))) {
                val result = transformation.filter(AnnotatedString(source))
                val mapping = result.offsetMapping
                for (offset in 0..source.length) {
                    val shown = mapping.originalToTransformed(offset)
                    assertThat(shown).isIn(0..result.text.length)
                    assertThat(mapping.transformedToOriginal(shown)).isEqualTo(offset)
                }
                for (offset in 0..result.text.length) {
                    assertThat(mapping.transformedToOriginal(offset)).isIn(0..source.length)
                }
            }
        }
    }
}
