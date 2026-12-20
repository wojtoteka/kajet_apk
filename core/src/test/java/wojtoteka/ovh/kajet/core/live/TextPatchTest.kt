package wojtoteka.ovh.kajet.core.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** „Cofnij" w tekście, do którego w międzyczasie ktoś dopisał. */
class TextPatchTest {

    @Test
    fun `bez cudzych zmian wychodzi dokladnie stan sprzed`() {
        assertThat(TextPatch.moved("Ala ma kota", "Ala ma kota", "Ala")).isEqualTo("Ala")
        assertThat(TextPatch.moved("Ala", "Ala ma kota", "Ala")).isEqualTo("Ala")
    }

    @Test
    fun `cudzy tekst tuz za moim zostaje, a moj sie nie dubluje`() {
        val undone = TextPatch.moved("Moje zdanie\n\nCudzy akapit", "Moje zdanie", "Moje")
        assertThat(undone).isEqualTo("Moje\n\nCudzy akapit")
        assertThat(TextPatch.moved(undone, "Moje", "Moje zdanie")).isEqualTo("Moje zdanie\n\nCudzy akapit")
    }

    @Test
    fun `zmiany nad i pod moja zostaja`() {
        val undone = TextPatch.moved(
            current = "# Nowy tytuł\n\nŚrodek **gruby** tu\n\nDopisany koniec",
            from = "# Tytuł\n\nŚrodek **gruby** tu",
            to = "# Tytuł\n\nŚrodek gruby tu",
        )
        assertThat(undone).isEqualTo("# Nowy tytuł\n\nŚrodek gruby tu\n\nDopisany koniec")
    }

    @Test
    fun `slowo poprawione w srodku pogrubienia nie rozbija znacznikow`() {
        val undone = TextPatch.moved("a **inne slowo** b", "a **moje slowo** b", "a moje slowo b")
        assertThat(undone).isEqualTo("a inne slowo b")
    }

    @Test
    fun `skasowany akapit wraca na swoje miejsce`() {
        val undone = TextPatch.moved("Raz poprawiony\n\nTrzy", "Raz\n\nTrzy", "Raz\n\nDwa\n\nTrzy")
        assertThat(undone).isEqualTo("Raz poprawiony\n\nDwa\n\nTrzy")
    }

    @Test
    fun `przy sporze o to samo slowo cudza wersja zostaje`() {
        assertThat(TextPatch.moved("kot pies", "kot mysz", "kot ryba")).isEqualTo("kot pies")
    }
}
