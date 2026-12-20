package wojtoteka.ovh.kajet.core.live

/**
 * Przeniesienie jednej zmiany tekstu na tekst, który się od tamtej pory ruszył.
 * Na tym stoi „Cofnij" w notatce, do której dopisuje ktoś jeszcze.
 *
 * To nie jest [LiveMerge.mergeText]. Tam przy sporze zostają obie wersje, jedna
 * pod drugą, bo żadna nie może przepaść. Cofana treść już raz była na ekranie
 * i właśnie ma zniknąć - zostawiona „na wszelki wypadek" dublowałaby tekst
 * zawsze, gdy ktoś dopisał coś zaraz za nim.
 */
object TextPatch {

    /**
     * [current] po zmianie prowadzącej z [from] do [to]. Cudze zmiany zostają.
     * Gdy ktoś zmienił dokładnie to samo miejsce, oddaje [current] bez zmian:
     * cudzego tekstu nie kasujemy, a połowa cofniętego formatu zostawiłaby
     * osierocony znacznik.
     */
    fun moved(current: String, from: String, to: String): String {
        if (current == from || current == to) return to
        if (from == to) return current

        val base = LiveMerge.wordTokens(from)
        val wanted = LiveMerge.wordTokens(to)
        val present = LiveMerge.wordTokens(current)
        val mine = LiveMerge.editHunks(base.size, wanted.size, MAX_EDITS) { i, j -> base[i] == wanted[j] }
            ?: return current
        val theirs = LiveMerge.editHunks(base.size, present.size, MAX_EDITS) { i, j -> base[i] == present[j] }
            ?: return current
        if (mine.any { own -> theirs.any { other -> clash(own, other) } }) return current

        val steps = (mine.map { Step(it, wanted, own = true) } + theirs.map { Step(it, present, own = false) })
            .sortedWith(compareBy<Step>({ it.hunk.oS }, { it.hunk.oE }, { !it.own }))
        val out = StringBuilder()
        var at = 0
        for (step in steps) {
            for (i in at until step.hunk.oS) out.append(base[i])
            for (i in step.hunk.aS until step.hunk.aE) out.append(step.side[i])
            at = maxOf(at, step.hunk.oE)
        }
        for (i in at until base.size) out.append(base[i])
        return out.toString()
    }

    private class Step(val hunk: LiveMerge.Hunk, val side: List<String>, val own: Boolean)

    /** Czy obie zmiany ruszają ten sam kawałek. Stanie tuż obok to jeszcze nie spór. */
    private fun clash(a: LiveMerge.Hunk, b: LiveMerge.Hunk): Boolean = a.oS < b.oE && b.oS < a.oE

    private const val MAX_EDITS = 4_000
}
