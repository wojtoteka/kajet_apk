package wojtoteka.ovh.kajet.editor.handwriting

import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.editor.StrokeChange

/**
 * Jedno pociągnięcie gumki po stronie [page], od przyłożenia do oderwania.
 * [start] to kreski strony sprzed pociągnięcia.
 *
 * Gumka tnie kreskę raz za razem: najpierw całą na dwa kawałki, zaraz potem te
 * kawałki na jeszcze mniejsze. Do historii mają iść tylko dwie rzeczy: kreski,
 * które były tu wcześniej, i kawałki, które zostały na końcu. Kawałki
 * pośrednie trafiały dotąd na listę „usunięte" - po „Cofnij" wracała cała
 * kreska, a pod nią jeszcze raz jej strzępy.
 */
internal class EraserSweep(val page: Int, private val start: List<InkStroke>) {

    private val startIds = start.mapTo(HashSet()) { it.id }
    private val gone = HashSet<String>()
    private val pieces = LinkedHashMap<String, InkStroke>()

    fun cut(removed: List<InkStroke>, added: List<InkStroke>) {
        for (stroke in removed) {
            if (stroke.id in startIds) gone += stroke.id else pieces -= stroke.id
        }
        for (stroke in added) pieces[stroke.id] = stroke
    }

    /** Całe pociągnięcie jako jeden krok; null, gdy niczego nie starło. */
    fun change(): StrokeChange? {
        if (gone.isEmpty()) return null
        // Miejsca w spisie liczone od stanu sprzed pociągnięcia: kreska wraca
        // między te same kreski, pod którymi i nad którymi leżała.
        val removed = start.withIndex().filter { it.value.id in gone }.map { it.index to it.value }
        return StrokeChange(page, removed, pieces.values.toList())
    }
}
