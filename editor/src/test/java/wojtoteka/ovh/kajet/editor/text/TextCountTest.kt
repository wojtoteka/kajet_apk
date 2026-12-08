package wojtoteka.ovh.kajet.editor.text

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import wojtoteka.ovh.kajet.editor.text.TextCount.Count

/*
  Licznik na górnym pasku notatki: liczy to, co widać, a nie zapis.
  Znaki ze spacjami, bez końców wierszy.
*/
class TextCountTest {

    @Test
    fun `pusta notatka to zero`() {
        assertThat(TextCount.of("")).isEqualTo(Count(0, 0))
    }

    @Test
    fun `zwykle zdanie - slowa i znaki ze spacjami`() {
        assertThat(TextCount.of("Ala ma kota.")).isEqualTo(Count(3, 12))
    }

    @Test
    fun `konce wierszy i puste wiersze nie sa znakami`() {
        assertThat(TextCount.of("raz dwa\n\ntrzy")).isEqualTo(Count(3, 11))
    }

    @Test
    fun `znaczniki formatu sie nie licza`() {
        val markdown = "**gruby** i <span style=\"color:#ff0000\">czerwony</span> <u>pod</u>"
        assertThat(TextCount.of(markdown)).isEqualTo(TextCount.of("gruby i czerwony pod"))
    }

    @Test
    fun `budowa wiersza sie nie liczy - naglowek, cytat, listy, zadania, ulozenie`() {
        val markdown = listOf(
            "# Tytuł",
            "> cytat",
            "- punkt",
            "1. numer",
            "- [ ] zadanie",
            "- [x] zrobione",
            "<p style=\"text-align:center\">środek</p>",
        ).joinToString("\n")
        assertThat(TextCount.of(markdown)).isEqualTo(Count(7, 5 + 5 + 5 + 5 + 7 + 8 + 6))
    }

    @Test
    fun `pozioma linia, zdjecie i rysunek nie maja slow`() {
        val markdown = "przed\n\n---\n\n![zdjęcie|60%](assets/a.png) ![](assets/b.png \"srodek\")\n\npo"
        assertThat(TextCount.of(markdown)).isEqualTo(Count(2, 7))
    }

    @Test
    fun `z odnosnika liczy sie sam opis`() {
        assertThat(TextCount.of("zobacz [stronę](https://kajet.ovh/a/b)")).isEqualTo(Count(2, 13))
    }

    @Test
    fun `tabelka liczy same komorki, bez kresek`() {
        val markdown = "| Imię | Wiek |\n| --- | --- |\n| Ala | 7 |"
        assertThat(TextCount.of(markdown)).isEqualTo(Count(4, 4 + 4 + 3 + 1))
    }

    @Test
    fun `kod liczy sie tak jak jest napisany, bez plotow`() {
        val markdown = "```python\nx = 2 ** 3  # potęga\n```"
        assertThat(TextCount.of(markdown)).isEqualTo(Count(4, "x = 2 ** 3  # potęga".length))
    }

    @Test
    fun `sam myslnik to nie slowo, a wyraz z lacznikiem to jedno slowo`() {
        assertThat(TextCount.of("tak – nie")).isEqualTo(Count(2, 9))
        assertThat(TextCount.of("biało-czerwony")).isEqualTo(Count(1, 14))
    }

    @Test
    fun `twarda spacja rozdziela slowa`() {
        assertThat(TextCount.of("w domu")).isEqualTo(Count(2, 6))
    }

    @Test
    fun `bez zaznaczenia nie ma licznika zaznaczenia`() {
        assertThat(TextCount.selection(TextFieldValue("Ala ma kota", TextRange(3)))).isNull()
    }

    @Test
    fun `zaznaczenie liczy sam zaznaczony kawalek`() {
        val field = TextFieldValue("Ala ma kota", TextRange(4, 11))
        assertThat(TextCount.selection(field)).isEqualTo(Count(2, 7))
    }

    @Test
    fun `zaznaczenie od konca do poczatku liczy sie tak samo`() {
        val field = TextFieldValue("Ala ma kota", TextRange(11, 4))
        assertThat(TextCount.selection(field)).isEqualTo(Count(2, 7))
    }

    @Test
    fun `zaznaczenie z ukrytym znacznikiem liczy tylko widoczne`() {
        val text = "to **grube** słowo"
        val field = TextFieldValue(text, TextRange(0, text.indexOf(" słowo")))
        assertThat(TextCount.selection(field)).isEqualTo(Count(2, 8))
    }

    @Test
    fun `zaznaczenie przez dwa akapity pomija koniec wiersza i kratki`() {
        val text = "# Tytuł\nraz dwa"
        val field = TextFieldValue(text, TextRange(0, text.length))
        assertThat(TextCount.selection(field)).isEqualTo(Count(3, 12))
    }

    @Test
    fun `cale zaznaczone pole daje to samo co cala notatka`() {
        val text = "**Ala** ma <span style=\"color:#00ff00\">kota</span>\n- i psa"
        val field = TextFieldValue(text, TextRange(0, text.length))
        assertThat(TextCount.selection(field)).isEqualTo(TextCount.of(text))
    }

    @Test
    fun `w bloku kodu gwiazdki i kratki sa trescia`() {
        val text = "# a **b**"
        val field = TextFieldValue(text, TextRange(0, text.length))
        assertThat(TextCount.selection(field, code = true)).isEqualTo(Count(2, 9))
    }
}
