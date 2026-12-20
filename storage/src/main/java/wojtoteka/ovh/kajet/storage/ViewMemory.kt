package wojtoteka.ovh.kajet.storage

import android.content.Context

/**
 * Miejsce, w którym notatkę ostatnio zostawiono: punkt treści w lewym górnym
 * rogu ekranu, przybliżenie i szerokość okna, przy której to było.
 */
data class RememberedView(val x: Float, val y: Float, val zoom: Float, val width: Float)

/*
  Widok notatki, osobno na każdym urządzeniu.

  Mapa myśli zapisywała go dotąd w samej notatce. Przybliżenie dobre na
  tablecie psuło przez to widok na stronie, a samo obejrzenie mapy było zmianą:
  notatka szła na górę „ostatnio zmienionych" i jechała na serwer. Notatka
  odręczna nie pamiętała go wcale i długi zeszyt otwierał się zawsze od góry.
*/
class ViewMemory(context: Context) {

    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun of(noteId: String): RememberedView? {
        val parts = prefs.getString(noteId, null)?.split(';') ?: return null
        if (parts.size != FIELDS) return null
        val numbers = parts.drop(1).map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return null }
        val (x, y, zoom, width) = numbers
        return if (zoom > 0f && width > 0f) RememberedView(x, y, zoom, width) else null
    }

    fun remember(noteId: String, view: RememberedView, now: Long = System.currentTimeMillis()) {
        if (noteId.isBlank() || view.zoom <= 0f || view.width <= 0f) return
        val edit = prefs.edit()
        edit.putString(noteId, listOf(now, view.x, view.y, view.zoom, view.width).joinToString(";"))

        // Najdawniej otwierane wypadają, żeby plik nie rósł bez końca.
        val others = prefs.all.filterKeys { it != noteId }
        if (others.size >= LIMIT) {
            others.entries
                .sortedBy { (_, value) -> (value as? String)?.substringBefore(';')?.toLongOrNull() ?: 0L }
                .take(others.size - LIMIT + 1)
                .forEach { edit.remove(it.key) }
        }
        edit.apply()
    }

    private companion object {
        const val FILE_NAME = "kajet-view"
        const val FIELDS = 5
        const val LIMIT = 400
    }
}
