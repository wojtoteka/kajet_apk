package wojtoteka.ovh.kajet.ink

import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.Rect
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import kotlin.math.max
import kotlin.math.min

/*
  Zdjęcia, pola tekstowe i kształty na kartce - tak, jak widzi je lasso.

  Lasso brało dotąd same kreski: zdjęcie czy pole w środku obrysu zostawało
  na miejscu, kiedy przeciągało się resztę rysunku. Miara jest ta sama co dla
  kreski (Strokes.inLasso): obiekt jest złapany, gdy większość jego punktów
  leży w obrysie. Dla prostokąta to siatka punktów na całym polu, dla kształtu
  - punkty na jego obrysie, bo linia czy strzałka pola nie mają.

  Czysta geometria, bez widoku: tej samej używa kartka (ramka zaznaczenia)
  i model (co zaznaczyć, co przesunąć).
*/
object PageObjects {

    /** Część punktów obiektu, która musi leżeć w obrysie - jak przy kresce. */
    const val LASSO_SHARE = 0.6f

    /** Siatka GRID × GRID punktów na polu zdjęcia albo pola tekstowego. */
    private const val GRID = 5

    /** Tyle punktów na każdym boku kształtu. */
    private const val EDGE_STEPS = 8

    /** Zdjęcie na kartce. Obrót nie wchodzi: kartka rysuje zdjęcia bez niego. */
    fun bounds(image: ImageElement): Rect =
        Rect(image.x, image.y, image.x + image.width, image.y + image.height)

    fun bounds(box: TextBoxElement): Rect =
        Rect(box.x, box.y, box.x + box.width, box.y + box.height)

    /** Obrysy obiektów o podanych [ids] - kolejno zdjęcia, pola i kształty. */
    fun bounds(
        images: List<ImageElement>,
        texts: List<TextBoxElement>,
        shapes: List<ShapeElement>,
        ids: Set<String>,
    ): List<Rect> {
        if (ids.isEmpty()) return emptyList()
        val result = ArrayList<Rect>()
        images.filter { it.id in ids }.mapTo(result) { bounds(it) }
        texts.filter { it.id in ids }.mapTo(result) { bounds(it) }
        shapes.filter { it.id in ids }.mapTo(result) { ShapeGeometry.bounds(it) }
        return result
    }

    /** Prostokąt obejmujący wszystkie podane; null, gdy nie ma żadnego. */
    fun union(rects: List<Rect>): Rect? {
        if (rects.isEmpty()) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (rect in rects) {
            left = min(left, rect.left)
            top = min(top, rect.top)
            right = max(right, rect.right)
            bottom = max(bottom, rect.bottom)
        }
        return Rect(left, top, right, bottom)
    }

    fun inLasso(image: ImageElement, polygon: List<Float>): Boolean =
        rectInLasso(bounds(image), polygon)

    fun inLasso(box: TextBoxElement, polygon: List<Float>): Boolean =
        rectInLasso(bounds(box), polygon)

    fun inLasso(shape: ShapeElement, polygon: List<Float>): Boolean {
        if (polygon.size < 6) return false
        val corners = ShapeGeometry.points(shape)
        val count = corners.size / 2
        if (count == 0) return false
        // Linia i strzałka to jeden odcinek, figura zamyka się do początku.
        val segments = if (shape.kind.open || count < 3) count - 1 else count
        if (segments <= 0) {
            return Strokes.pointInPolygon(corners[0], corners[1], polygon)
        }
        var inside = 0
        var all = 0
        for (segment in 0 until segments) {
            val from = segment
            val to = (segment + 1) % count
            for (step in 0 until EDGE_STEPS) {
                val t = step / EDGE_STEPS.toFloat()
                val x = corners[from * 2] + (corners[to * 2] - corners[from * 2]) * t
                val y = corners[from * 2 + 1] + (corners[to * 2 + 1] - corners[from * 2 + 1]) * t
                all++
                if (Strokes.pointInPolygon(x, y, polygon)) inside++
            }
        }
        // Koniec otwartej linii nie jest początkiem żadnego odcinka.
        if (segments < count) {
            all++
            if (Strokes.pointInPolygon(corners[(count - 1) * 2], corners[(count - 1) * 2 + 1], polygon)) inside++
        }
        return inside.toFloat() / all >= LASSO_SHARE
    }

    private fun rectInLasso(rect: Rect, polygon: List<Float>): Boolean {
        if (polygon.size < 6 || rect.width <= 0f || rect.height <= 0f) return false
        var inside = 0
        for (row in 0 until GRID) {
            val y = rect.top + rect.height * (row + 0.5f) / GRID
            for (column in 0 until GRID) {
                val x = rect.left + rect.width * (column + 0.5f) / GRID
                if (Strokes.pointInPolygon(x, y, polygon)) inside++
            }
        }
        return inside.toFloat() / (GRID * GRID) >= LASSO_SHARE
    }
}
