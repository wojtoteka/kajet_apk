package wojtoteka.ovh.kajet.editor

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import wojtoteka.ovh.kajet.core.live.LiveMerge
import wojtoteka.ovh.kajet.core.live.TextPatch

/*
  Przeniesienie JEDNEJ zmiany na treść, która mogła się od tamtej pory ruszyć.

  Krok cofania pamięta stan przed i po. Podstawienie całego stanu „przed"
  działało, dopóki nic poza historią nie ruszało notatki - a rusza ją edycja na
  żywo, strona i KajetAI. „Cofnij" zabierało wtedy razem z własną zmianą także
  to, co w międzyczasie dopisał ktoś inny, i „Ponów" już tego nie oddawało.

  Teraz cofa się tylko różnica między stanami, rzecz po rzeczy (węzeł, pole,
  zdjęcie, strona), a reszta zostaje taka, jaka jest. Gdy tę samą rzecz zmieniły
  obie strony, rozstrzyga to samo scalanie, co przy edycji na żywo.
*/
internal object Patch {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * [current] po zmianie, która prowadzi ze stanu [from] do [to]. Gdy nic
     * nie działo się obok, wychodzi dokładnie [to].
     */
    fun <T : Any> list(
        current: List<T>,
        from: List<T>,
        to: List<T>,
        serializer: KSerializer<T>,
        id: (T) -> String,
        /** Poprawka scalonej rzeczy: napisy cofają się słowami ([TextPatch]), nie w całości. */
        settle: (from: T, to: T, current: T, merged: T) -> T = { _, _, _, merged -> merged },
    ): List<T> {
        if (current == from || current == to) return to
        val before = from.associateBy(id)
        val after = to.associateBy(id)

        val result = ArrayList<T>(current.size)
        for (item in current) {
            val old = before[id(item)]
            val new = after[id(item)]
            when {
                // Nie było tej rzeczy w kroku - dołożył ją ktoś inny.
                old == null && new == null -> result += item
                // Krok ją kasuje. Rzecz zmieniona w międzyczasie zostaje:
                // zmiana wygrywa ze skasowaniem, jak przy edycji na żywo.
                new == null -> if (item != old) result += item
                old == new || item == new -> result += item
                old == null || item == old -> result += new
                else -> result += settle(old, new, item, merged(old, new, item, serializer))
            }
        }

        val present = result.mapTo(HashSet(), id)
        var previous: String? = null
        for (item in to) {
            val key = id(item)
            if (key !in before && key !in present) {
                val at = previous?.let { last -> result.indexOfFirst { id(it) == last } + 1 } ?: 0
                result.add(at, item)
                present += key
            }
            if (key in present) previous = key
        }
        return result
    }

    /** Tekst notatki po zmianie z [from] na [to]; dopisane obok zostaje. */
    fun text(current: String, from: String, to: String): String = TextPatch.moved(current, from, to)

    private fun <T : Any> merged(from: T, to: T, current: T, serializer: KSerializer<T>): T {
        val value = LiveMerge.merge3(
            base = json.encodeToJsonElement(serializer, from),
            mine = json.encodeToJsonElement(serializer, to),
            theirs = json.encodeToJsonElement(serializer, current),
        ) ?: return to
        return runCatching { json.decodeFromJsonElement(serializer, value) }.getOrDefault(to)
    }
}
