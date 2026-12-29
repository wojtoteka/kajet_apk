package wojtoteka.ovh.kajet.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import android.graphics.Bitmap
import android.graphics.RectF
import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.PageBackground
import wojtoteka.ovh.kajet.core.model.Rect
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class OnScreenPage(
    val index: Int,
    val width: Float,
    val height: Float,
    val background: PageBackground,
    var strokes: List<InkStroke>,
    var images: List<ImageElement> = emptyList(),
    var shapes: List<ShapeElement> = emptyList(),
    var texts: List<TextBoxElement> = emptyList(),
)

interface CanvasListener {
    fun strokeFinished(page: Int, stroke: InkStroke)
    fun eraserPassed(page: Int, x: Float, y: Float, radius: Float, wholeStroke: Boolean)

    fun eraserFinished()
    fun lassoFinished(page: Int, polygon: List<Float>)

    /**
     * Przeciągnięte zaznaczenie puszczone o ([dx], [dy]) od miejsca startu.
     * Zwraca false, gdy dokument się nie zmieni - kartka wraca wtedy od razu
     * do tego, co ma, zamiast czekać na nowe strony.
     */
    fun selectionDropped(dx: Float, dy: Float): Boolean

    /**
     * Zaznaczenie w drodze: przesunięte o ([dx], [dy]) od miejsca chwytu.
     * Kreski, zdjęcia i kształty przesuwa sama kartka; pola tekstowe leżą
     * nad nią w Compose i muszą jechać za ręką same. (0, 0) - chwyt
     * przerwany, wszystko wraca na miejsce.
     */
    fun selectionDragging(dx: Float, dy: Float) = Unit

    /** Nowy obrys lassem zaczęty poza zaznaczeniem - poprzednie przestaje obowiązywać. */
    fun selectionCleared() = Unit
    fun viewChanged(offsetX: Float, offsetY: Float, zoom: Float)

    /** Palec stuknął w zdjęcie - bez ruchu i bez rysowania. */
    fun imageTapped(page: Int, id: String)

    /** Stuknięcie w pole tekstowe (także CODE). Domyślnie puste - okno rysunku pól nie ma. */
    fun textTapped(page: Int, id: String) = Unit
    fun emptyAreaTapped()

    /*
      Kształty. Domyślne ciała są puste, bo z kartki korzysta też okno rysunku
      w notatce tekstowej, a tam kształtów nie ma.
    */

    /** Przeciągnięcie skończone: gotowy kształt bez nazwy - nazwę nadaje model. */
    fun shapeDrawn(page: Int, shape: ShapeElement) = Unit

    /** Stuknięcie w kształt albo w puste miejsce ([id] równe null). */
    fun shapeTapped(page: Int, id: String?) = Unit
}

@SuppressLint("ViewConstructor")
class StrokeCanvas(context: Context) : FrameLayout(context) {

    private val renderer: CanvasStrokeRenderer = InkRenderer.create()

    var listener: CanvasListener? = null

    var pages: List<OnScreenPage> = emptyList()
        set(value) {
            field = value
            if (dragDropped) forgetDrag()
            rebuildStrokes()
            // Pages arrive from the model after the view has been sized, so fitting the
            // width has to work from here too.
            placeFirstTime()
            invalidate()
        }

    private var fitted = false

    var tool: EditorTool = EditorTool.PEN
    var settings: PenSettings = PenSettings(
        penColor = Color.BLACK,
        highlighterColor = Color.YELLOW,
    )

    var shapeSettings: ShapeSettings = ShapeSettings(color = Color.BLACK)

    /** Blokada proporcji 1:1 włączona na stałe w panelu kształtu. */
    var shapeSquareLocked: Boolean = false

    var fingerDraws: Boolean = false

    var paperColor: Int = Color.WHITE
    var ruleColor: Int = Color.LTGRAY
    var deskColor: Int = Color.GRAY
    var selectionColor: Int = Color.BLUE

    var selected: List<InkStroke> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    /**
     * Zdjęcia, pola tekstowe i kształty złapane lassem razem z kreskami -
     * po id, bo leżą w [pages]. Strona ta sama co kresek: [selectionPage].
     */
    var selectedObjects: Set<String> = emptySet()
        set(value) {
            field = value
            invalidate()
        }
    var selectionPage: Int = -1

    private val hasSelection: Boolean
        get() = selected.isNotEmpty() || selectedObjects.isNotEmpty()

    /** Bitmapy załączników. Kartka rysuje zdjęcia POD atramentem. */
    var imageBitmaps: Map<String, Bitmap> = emptyMap()
        set(value) {
            field = value
            invalidate()
        }

    var offsetX: Float = 0f
        private set
    var offsetY: Float = 0f
        private set
    var zoom: Float = 1f
        private set

    private val engineStrokes = HashMap<Int, MutableList<Stroke>>()

    private val fallbackStrokes = HashMap<Int, MutableList<InkStroke>>()

    private val meshes = MeshCache<Stroke>()

    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    // Wnętrze ramki zaznaczenia jest lekko podbarwione: widać, że to rzecz,
    // którą da się chwycić i przeciągnąć, a nie sam obrys.
    private val selectionFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fallbackPath = Path()

    private val docToView = Matrix()
    private val viewToDoc = Matrix()
    private val pageMatrix = Matrix()
    private val buffer = FloatArray(2)

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val imageDst = RectF()

    private val shapePainter = ShapePainter()

    // Kształt rysowany właśnie rysikiem: żyje tylko tutaj, do dokumentu wchodzi
    // dopiero po oderwaniu ręki.
    private var draft: ShapeElement? = null
    private var draftTemplate: ShapeElement? = null
    private var draftPage = -1
    private var shapeDragging = false
    private var shapeStartX = 0f
    private var shapeStartY = 0f
    private var shapeLastX = 0f
    private var shapeLastY = 0f
    private var squareFinger = -1

    // Stuknięcie palcem: wybiera zdjęcie albo odznacza, co było wybrane.
    private var tapPointerId = -1
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapDownTime = 0L
    private var tapCandidate = false

    // Touch state

    private var drawingPointerId = -1

    // Mokra kreska żyje na tym samym canvasie co suche. InProgressStrokesView
    // z warstwą frontowego bufora zakrywał na części urządzeń pasek edytora
    // i świeżo dopisane kreski, więc rysujemy ją sami.
    private var wet: InProgressStroke? = null
    private var wetPage = -1
    private var wetTool: EditorTool = EditorTool.PEN
    private var wetStartTime = 0L
    private val wetBuffer = MutableStrokeInputBatch()

    // Pisak przyłożony do ekranu. Mokrej kreski może przy tym nie być: rysik
    // jedzie po biurku obok kartki, a atrament czeka, aż wróci na kartkę.
    private var penDown = false
    private var penBrush: Brush? = null

    // Poprzedni punkt pisaka w układzie dokumentu. Z niego liczy się miejsce,
    // w którym ręka przecięła brzeg kartki.
    private var penPrevX = Float.NaN
    private var penPrevY = Float.NaN
    private var penPrevTime = 0L

    private var lastStylusTime = 0L
    private var stylusDown = false

    private val lasso = ArrayList<Float>()
    private var movingSelection = false
    private var lastX = 0f
    private var lastY = 0f

    // Przeciąganie zaznaczenia przesuwa gotowe kreski na ekranie, a dokument
    // zmienia się raz, po puszczeniu. Przeliczanie punktów przy każdym ruchu
    // ręki kosztowało przy 500 kreskach ponad pół sekundy na klatkę.
    private val draggedIds = HashSet<String>()
    private var dragMeshes: List<Stroke> = emptyList()
    private var dragX = 0f
    private var dragY = 0f

    // Puszczone, a nowe strony jeszcze nie doszły: do tego czasu kreski
    // zostają tam, gdzie je puszczono, żeby nie mignęły na starym miejscu.
    private var dragDropped = false

    private var eraserX = Float.NaN
    private var eraserY = Float.NaN

    /*
      Trwa ścieranie - czymkolwiek: gumką z paska, odwróconym rysikiem albo
      rysikiem z wciśniętym przyciskiem na boku. Ruch i oderwanie pytały
      wcześniej tylko o narzędzie z paska, więc gumka na końcu rysika przy
      wybranym pisaku nie kończyła gestu: kółko gumki zostawało na kartce,
      a starcie nie trafiało do historii cofania. Przy lassie ruch gumki
      rysował obrys zamiast ścierać.
    */
    private var erasing = false

    /** Czy ten gest ściera całe kreski (gumka do kresek z paska, nie rysik). */
    private var erasingWhole = false

    // Gumka rośnie przy szybkim mazaniu. Promień z ostatniego ruchu wyciera,
    // kółko na ekranie pokazuje, ile gumka ma teraz.
    private val eraserReach = EraserReach(resources.displayMetrics.density)
    private var eraserRadiusNow = 0f

    private var fingerIds = intArrayOf(-1, -1)
    private var lastCenterX = 0f
    private var lastCenterY = 0f
    private var lastSpan = 0f
    private val fingerStarts = arrayOf(FloatArray(2), FloatArray(2))

    // Czy ruch palców zdążył już przekroczyć próg. Drgania opartej ręki
    // poniżej progu nie ruszają kartki.
    private var panStarted = false

    // Gest, który zaczął się na pustym biurku: tak wygląda dłoń oparta obok
    // kartki, więc nie przesuwa widoku.
    private var deskGesture = false

    // Widok sprzed gestu. Dłoń kładzie się zwykle chwilę przed rysikiem,
    // więc to, co zdążyła przesunąć, wraca na miejsce.
    private var viewBeforeX = 0f
    private var viewBeforeY = 0f
    private var viewBeforeZoom = 1f
    private var fingersDownTime = 0L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        setWillNotDraw(false)
    }

    // View placement

    fun setView(x: Float, y: Float, scale: Float) {
        offsetX = x
        offsetY = y
        zoom = scale.coerceIn(MIN_ZOOM, MAX_ZOOM)
        refreshMatrices()
        invalidate()
    }

    fun fitWidth() {
        val page = pages.firstOrNull() ?: return
        if (width == 0) return
        val scale = (width - 2 * DESK_MARGIN) / page.width
        setView(-DESK_MARGIN / scale, 0f, scale)
        fitted = true
        listener?.viewChanged(offsetX, offsetY, zoom)
    }

    /**
     * Przywraca położenie i przybliżenie kartki zapamiętane przez ekran -
     * po obrocie tabletu albo po tym, jak system zabił proces w tle.
     *
     * Ustawia [fitted], żeby dopasowanie do szerokości nie nadpisało tego przy
     * pierwszym nadaniu rozmiaru.
     */
    fun restoreView(x: Float, y: Float, scale: Float) {
        fitted = true
        setView(x, y, scale)
    }

    private var returning: FloatArray? = null

    /**
     * Wraca do miejsca z poprzedniego otwarcia notatki. [forWidth] to
     * szerokość ekranu z tamtej chwili: w drugim ustawieniu tabletu
     * przybliżenie zmienia się tak, żeby w oknie było tyle samo kartki.
     * Czeka na rozmiar i strony, bo bez nich nie ma do czego się dosunąć.
     */
    fun returnTo(x: Float, y: Float, scale: Float, forWidth: Float) {
        returning = floatArrayOf(x, y, scale, forWidth)
        placeFirstTime()
    }

    private fun placeFirstTime() {
        if (fitted || width == 0 || pages.isEmpty()) return
        val back = returning
        if (back == null) {
            fitWidth()
            return
        }
        returning = null
        fitted = true
        setView(back[0], back[1], back[2] * width / back[3])
        // Kartek mogło od tamtej pory ubyć na innym urządzeniu.
        clampView()
        refreshMatrices()
        listener?.viewChanged(offsetX, offsetY, zoom)
    }

    /** Przesuwa kartkę o [pixels] w górę ekranu. */
    fun scrollBy(pixels: Float) {
        setView(offsetX, offsetY + pixels / zoom, zoom)
        listener?.viewChanged(offsetX, offsetY, zoom)
    }

    private fun refreshMatrices() {
        docToView.reset()
        docToView.postTranslate(-offsetX, -offsetY)
        docToView.postScale(zoom, zoom)

        viewToDoc.reset()
        viewToDoc.postScale(1f / zoom, 1f / zoom)
        viewToDoc.postTranslate(offsetX, offsetY)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        placeFirstTime()
        refreshMatrices()
    }

    // Page layout in one coordinate system

    /*
      Górna krawędź strony [index] w układzie dokumentu.

      Indeks jest przycinany do tego, co naprawdę jest na ekranie. Zaznaczenie
      lassem zapamiętuje numer strony, a strony potrafią zniknąć spod niego -
      przy kasowaniu strony albo przy scaleniu wszystkich w jedną (tryb
      przewijania). Gołe `pages[i]` leciało wtedy poza zakres WEWNĄTRZ onDraw,
      czyli przy każdym przerysowaniu kartki.
    */
    private fun topEdge(index: Int): Float {
        var y = 0f
        val last = index.coerceAtMost(pages.size)
        for (i in 0 until last) {
            y += pages[i].height + PAGE_GAP
        }
        return y
    }

    fun pageAt(docX: Float, docY: Float): Int {
        var y = 0f
        for (page in pages) {
            if (docY >= y && docY <= y + page.height && docX >= 0f && docX <= page.width) {
                return page.index
            }
            y += page.height + PAGE_GAP
        }
        return -1
    }

    private fun nearestPage(docY: Float): Int {
        if (pages.isEmpty()) return -1
        var y = 0f
        for (page in pages) {
            if (docY <= y + page.height + PAGE_GAP / 2f) return page.index
            y += page.height + PAGE_GAP
        }
        return pages.last().index
    }

    private fun toDoc(x: Float, y: Float): FloatArray {
        buffer[0] = x
        buffer[1] = y
        viewToDoc.mapPoints(buffer)
        return buffer
    }

    // Drawing

    private fun rebuildStrokes() {
        val live = HashSet<String>()
        val dragged = ArrayList<Stroke>(draggedIds.size)
        engineStrokes.clear()
        fallbackStrokes.clear()
        for (page in pages) {
            val ready = ArrayList<Stroke>(page.strokes.size)
            val fallback = ArrayList<InkStroke>()
            for (stroke in page.strokes) {
                live += stroke.id
                val mesh = meshes.meshFor(stroke) { source ->
                    runCatching { Strokes.toEngine(source) }
                        .getOrNull()
                        ?.takeIf { it.inputs.size > 0 }
                }
                // A stroke saved in the file must never disappear from the screen.
                when {
                    mesh == null -> if (stroke.pointCount > 0) fallback += stroke
                    stroke.id in draggedIds -> dragged += mesh
                    else -> ready += mesh
                }
            }
            engineStrokes[page.index] = ready
            if (fallback.isNotEmpty()) fallbackStrokes[page.index] = fallback
        }
        dragMeshes = dragged
        meshes.retain(live)
    }

    /*
      Wyjątek z rysowania leci prosto na wątek główny i ubija aplikację -
      z tego nie ma ekranu błędu, bo to samo rysowanie jest zepsute. Kartka bez
      jednej klatki jest lepsza niż zamknięty Kajet, więc awaria rysowania
      zostaje w dzienniku, a canvas wraca do stanu sprzed próby: `restoreToCount`
      domyka wszystkie `save` porzucone w połowie.
    */
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val checkpoint = canvas.save()
        try {
            drawEverything(canvas)
        } catch (failure: Throwable) {
            Log.e("Kajet", "Kartka się nie narysowała", failure)
        } finally {
            canvas.restoreToCount(checkpoint)
        }
    }

    private fun drawEverything(canvas: Canvas) {
        // Compose trzyma widoki z clipChildren=false, więc canvas nie jest
        // przycięty do naszych granic. Bez własnego przycięcia drawColor
        // zalewa całe okno i zamalowuje pasek edytora nad kartką.
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawColor(deskColor)
        if (pages.isEmpty()) return

        paperPaint.color = paperColor
        rulePaint.color = ruleColor

        var top = 0f
        for (page in pages) {
            val viewBottom = (top + page.height - offsetY) * zoom
            val viewTop = (top - offsetY) * zoom
            if (viewBottom >= -32f && viewTop <= height + 32f) {
                drawPage(canvas, page, top)
            }
            top += page.height + PAGE_GAP
        }

        if (lasso.size >= 4) drawLasso(canvas)
        if (hasSelection) drawSelectionFrame(canvas)
        if (!eraserX.isNaN()) drawEraserCircle(canvas)
    }

    private fun drawPage(canvas: Canvas, page: OnScreenPage, top: Float) {
        val left = -offsetX * zoom
        val topY = (top - offsetY) * zoom
        val right = left + page.width * zoom
        val bottom = topY + page.height * zoom

        canvas.drawRect(left, topY, right, bottom, paperPaint)

        canvas.save()
        canvas.clipRect(left, topY, right, bottom)
        drawBackground(canvas, page, left, topY)

        // Zdjęcia leżą pod atramentem: po wklejonym obrazku da się pisać.
        // Złapane lassem jadą za ręką, tak jak kreski.
        val dragging = page.index == selectionPage && draggedIds.isNotEmpty()
        for (image in page.images) {
            val bitmap = imageBitmaps[image.asset] ?: continue
            val shiftX = if (dragging && image.id in draggedIds) dragX else 0f
            val shiftY = if (dragging && image.id in draggedIds) dragY else 0f
            imageDst.set(
                left + (image.x + shiftX) * zoom,
                topY + (image.y + shiftY) * zoom,
                left + (image.x + shiftX + image.width) * zoom,
                topY + (image.y + shiftY + image.height) * zoom,
            )
            canvas.drawBitmap(bitmap, null, imageDst, imagePaint)
        }

        pageMatrix.set(docToView)
        pageMatrix.preTranslate(0f, top)

        // Kształty leżą nad zdjęciami, ale pod atramentem: po wstawionym
        // kształcie da się pisać, a wypełnienie nie zakrywa notatek.
        val drafted = if (draftPage == page.index) draft else null
        if (page.shapes.isNotEmpty() || drafted != null) {
            canvas.save()
            canvas.concat(pageMatrix)
            if (dragging && page.shapes.any { it.id in draggedIds }) {
                shapePainter.draw(canvas, page.shapes.filterNot { it.id in draggedIds })
                canvas.save()
                canvas.translate(dragX, dragY)
                shapePainter.draw(canvas, page.shapes.filter { it.id in draggedIds })
                canvas.restore()
            } else {
                shapePainter.draw(canvas, page.shapes)
            }
            drafted?.let { shapePainter.draw(canvas, it) }
            canvas.restore()
        }

        // CanvasStrokeRenderer nie nakłada podanej macierzy na canvas - dostaje
        // ją tylko do jakości teselacji. Transformację trzeba nałożyć samemu,
        // inaczej kreski lądują w surowych współrzędnych strony: obok miejsca
        // pisania, w innej skali i znikają, gdy kartka odjedzie spod nich.
        canvas.save()
        canvas.concat(pageMatrix)
        for (stroke in engineStrokes[page.index].orEmpty()) {
            renderer.draw(canvas, stroke, pageMatrix)
        }
        if (page.index == selectionPage && dragMeshes.isNotEmpty()) {
            canvas.save()
            canvas.translate(dragX, dragY)
            for (stroke in dragMeshes) {
                renderer.draw(canvas, stroke, pageMatrix)
            }
            canvas.restore()
        }
        if (wetPage == page.index) {
            wet?.let { renderer.draw(canvas, it, pageMatrix) }
        }
        canvas.restore()
        fallbackStrokes[page.index]?.let { drawFallback(canvas, it) }
        canvas.restore()

        rulePaint.strokeWidth = 1f
        canvas.drawRect(left, topY, right, bottom, rulePaint)
    }

    private fun drawBackground(canvas: Canvas, page: OnScreenPage, left: Float, top: Float) {
        val s = zoom
        rulePaint.strokeWidth = max(1f, 0.6f * s)
        val pageWidth = page.width * s
        val pageHeight = page.height * s

        when (page.background) {
            PageBackground.PLAIN -> Unit

            PageBackground.LINED -> {
                var y = LINE_SPACING
                while (y < page.height) {
                    canvas.drawLine(left, top + y * s, left + pageWidth, top + y * s, rulePaint)
                    y += LINE_SPACING
                }
            }

            PageBackground.GRID -> {
                var y = GRID_SPACING
                while (y < page.height) {
                    canvas.drawLine(left, top + y * s, left + pageWidth, top + y * s, rulePaint)
                    y += GRID_SPACING
                }
                var x = GRID_SPACING
                while (x < page.width) {
                    canvas.drawLine(left + x * s, top, left + x * s, top + pageHeight, rulePaint)
                    x += GRID_SPACING
                }
            }

            PageBackground.DOTS -> {
                val radius = max(1f, 0.9f * s)
                rulePaint.style = Paint.Style.FILL
                var y = GRID_SPACING
                while (y < page.height) {
                    var x = GRID_SPACING
                    while (x < page.width) {
                        canvas.drawCircle(left + x * s, top + y * s, radius, rulePaint)
                        x += GRID_SPACING
                    }
                    y += GRID_SPACING
                }
                rulePaint.style = Paint.Style.STROKE
            }

            PageBackground.STAVE -> {
                var y = STAVE_SPACING
                while (y + 4 * STAVE_SPACING < page.height) {
                    for (i in 0 until 5) {
                        val line = top + (y + i * STAVE_SPACING) * s
                        canvas.drawLine(
                            left + STAVE_MARGIN * s,
                            line,
                            left + pageWidth - STAVE_MARGIN * s,
                            line,
                            rulePaint,
                        )
                    }
                    y += 5 * STAVE_SPACING + STAVE_GAP
                }
            }
        }

        // The margin rule, the same one that runs through the whole app.
        if (page.background != PageBackground.PLAIN) {
            rulePaint.strokeWidth = max(1f, 0.9f * s)
            canvas.drawLine(
                left + PAGE_MARGIN * s,
                top,
                left + PAGE_MARGIN * s,
                top + pageHeight,
                rulePaint,
            )
        }
    }

    private fun drawFallback(canvas: Canvas, strokes: List<InkStroke>) {
        canvas.save()
        canvas.concat(pageMatrix)
        for (stroke in strokes) {
            val count = stroke.pointCount
            if (count == 0) continue
            fallbackPaint.color = stroke.color
            fallbackPaint.strokeWidth = stroke.size.coerceAtLeast(0.4f)

            if (count == 1) {
                fallbackPaint.style = Paint.Style.FILL
                canvas.drawCircle(stroke.x(0), stroke.y(0), stroke.size / 2f, fallbackPaint)
                fallbackPaint.style = Paint.Style.STROKE
                continue
            }

            fallbackPath.reset()
            fallbackPath.moveTo(stroke.x(0), stroke.y(0))
            for (i in 1 until count) {
                fallbackPath.lineTo(stroke.x(i), stroke.y(i))
            }
            canvas.drawPath(fallbackPath, fallbackPaint)
        }
        canvas.restore()
    }

    private fun drawLasso(canvas: Canvas) {
        val path = Path()
        val point = FloatArray(2)
        for (i in 0 until lasso.size / 2) {
            point[0] = lasso[i * 2]
            point[1] = lasso[i * 2 + 1]
            docToView.mapPoints(point)
            if (i == 0) path.moveTo(point[0], point[1]) else path.lineTo(point[0], point[1])
        }
        selectionPaint.color = selectionColor
        canvas.drawPath(path, selectionPaint)
    }

    private fun drawSelectionFrame(canvas: Canvas) {
        // Zaznaczenie ze strony, której już nie ma, nie ma czego obrysować.
        if (selectionPage !in pages.indices) return
        val box = selectionBounds() ?: return
        val top = topEdge(selectionPage.coerceAtLeast(0))
        val viewLeft = (box.left + dragX - offsetX) * zoom
        val viewTop = (box.top + dragY + top - offsetY) * zoom
        val viewRight = (box.right + dragX - offsetX) * zoom
        val viewBottom = (box.bottom + dragY + top - offsetY) * zoom
        selectionFillPaint.color = selectionColor
        selectionFillPaint.alpha = SELECTION_FILL_ALPHA
        canvas.drawRect(viewLeft - 8f, viewTop - 8f, viewRight + 8f, viewBottom + 8f, selectionFillPaint)
        selectionPaint.color = selectionColor
        canvas.drawRect(viewLeft - 8f, viewTop - 8f, viewRight + 8f, viewBottom + 8f, selectionPaint)
    }

    private fun drawEraserCircle(canvas: Canvas) {
        eraserPaint.color = selectionColor
        eraserPaint.strokeWidth = 2f
        val point = floatArrayOf(eraserX, eraserY)
        docToView.mapPoints(point)
        val radius = if (settings.eraserFollowsSpeed) {
            val scale = eraserReach.scaleAt(SystemClock.uptimeMillis())
            // Rysik stanął i nie przysyła ruchu: kółko i tak ma się skurczyć
            // do zwykłej gumki, więc kartka rysuje się, dopóki nie wróci.
            if (scale > 1.01f) postInvalidateOnAnimation()
            EraserReach.radius(settings.eraserRadius, scale)
        } else {
            settings.eraserRadius
        }
        canvas.drawCircle(point[0], point[1], radius * zoom, eraserPaint)
    }

    // Touch

    /*
      Kartka to powierzchnia pisania: nad nią rysik ma drgać, nad paskami
      narzędzi i menu - nie. Najechanie i zjazd zgłaszają się same; PenHaptics
      odrzuca powtórki po jednym porównaniu.
    */
    override fun onHoverEvent(event: MotionEvent): Boolean {
        PenHaptics.diagnose(event)
        val type = event.getToolType(0)
        if (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) {
            // Rysik nad ekranem znaczy, że ręka za chwilę pisze: to, co teraz
            // dotyka szyby, jest dłonią, nawet jeśli rysik jeszcze nie dotknął.
            lastStylusTime = event.eventTime
            if (event.actionMasked != MotionEvent.ACTION_HOVER_EXIT) stylusArrived(event.eventTime)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE ->
                PenHaptics.surfaceHover(context, true)
            MotionEvent.ACTION_HOVER_EXIT ->
                PenHaptics.surfaceHover(context, false)
        }
        return super.onHoverEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val id = event.getPointerId(index)
        val type = event.getToolType(index)

        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            val stylusIndex = (0 until event.pointerCount).firstOrNull { pointer ->
                val pointerType = event.getToolType(pointer)
                pointerType == MotionEvent.TOOL_TYPE_STYLUS ||
                    pointerType == MotionEvent.TOOL_TYPE_ERASER
            }
            if (stylusIndex != null) PenHaptics.vibrate(this, event, stylusIndex, moving = true)
        }

        if (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) {
            lastStylusTime = event.eventTime
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                    PenHaptics.vibrate(this, event, index, moving = false)
            }
        }

        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> onDown(event, index, id, type)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> onUp(event, index, id)
            MotionEvent.ACTION_CANCEL -> {
                cancel(event.eventTime)
                true
            }
            else -> false
        }
    }

    private fun onDown(event: MotionEvent, index: Int, id: Int, type: Int): Boolean {
        val stylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        val finger = !stylus && type != MotionEvent.TOOL_TYPE_MOUSE

        if (dragDropped) clearDrag()

        // Rysik Lenovo gubi zamówiony profil, gdy aplikacja schodzi w tło
        // albo rysik zaśnie. Przypomnienie tuż przed kreską jest tanie (idzie
        // wątkiem w tle i odrzuca powtórki), a pilnuje, żeby drganie było.
        if (stylus) {
            // Dotknięcie kartki bez wcześniejszego najechania (nie każdy
            // rysik je zgłasza) też znaczy „jestem nad powierzchnią pisania".
            PenHaptics.surfaceHover(context, true)
        }

        /*
          Drugi palec w trakcie rysowania kształtu prosi o proporcje 1:1, a nie
          o przesuwanie kartki.

          Dłoń oparta obok rysika też przychodzi jako palec, więc liczy się
          tylko dotknięcie wielkości opuszka. Kto woli pewność zamiast gestu,
          włącza blokadę w panelu kształtu albo trzyma Shift.
        */
        if (shapeDragging && finger && id != drawingPointerId && squareFinger < 0 &&
            event.getTouchMajor(index) <= fingertipReach()
        ) {
            squareFinger = id
            updateDraft(event)
            invalidate()
            return true
        }

        // Drugi palec na ekranie zawsze znaczy „przesuwam kartkę", nawet kiedy
        // palec rysuje. Kreska zaczęta pierwszym palcem znika, bo i tak brała się
        // z tego, że ktoś chciał chwycić stronę, a nie pisać.
        if (finger && !stylusDown && drawingPointerId >= 0 && fingerIds[0] < 0) {
            val writing = drawingPointerId
            val writingIndex = event.findPointerIndex(writing)
            abandonStroke()
            beginFingers(event.eventTime)
            if (writingIndex >= 0) {
                rememberFinger(writing, event.getX(writingIndex), event.getY(writingIndex), event)
            }
            rememberFinger(id, event.getX(index), event.getY(index), event)
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        if (stylus) {
            stylusDown = true
            // The stylus wins. A palm already resting on the screen stops working.
            stylusArrived(event.eventTime)
            // Zaznaczenie niesione palcem zostaje tam, gdzie je puszczono -
            // rysik nie przejmuje cudzego chwytu w połowie ruchu.
            if (movingSelection && drawingPointerId != id) {
                dropSelection()
                drawingPointerId = -1
            }
        } else if (rejectPalm(event)) {
            return true
        }

        val docPoint = toDoc(event.getX(index), event.getY(index))
        val docX = docPoint[0]
        val docY = docPoint[1]

        // Odwrócony rysik albo przycisk na jego boku ściera, cokolwiek jest
        // wybrane na pasku - po oderwaniu wraca narzędzie, jak na stronie.
        val stylusEraser = type == MotionEvent.TOOL_TYPE_ERASER ||
            (type == MotionEvent.TOOL_TYPE_STYLUS && (event.buttonState and SIDE_BUTTONS) != 0)
        // A mouse draws too, so notes opened on a computer are not scroll-only.
        val drawing = stylus || fingerDraws || type == MotionEvent.TOOL_TYPE_MOUSE

        if (!drawing) {
            /*
              Zaznaczenie chwyta się też palcem, jak wycinek w Paincie. Palec,
              który przewija kartkę, przesuwał wcześniej stronę spod
              zaznaczenia, więc do przeciągania trzeba było szukać rysika.
              Przewija dalej wszędzie poza ramką, a drugi palec i tak zamienia
              chwyt w przesuwanie kartki. Z biurka chwytu nie ma: zaznaczenie
              leży na kartce, a obok niej opiera się dłoń.
            */
            val desk = onDesk(docX, docY)
            if (fingerIds[0] < 0 && !desk && inSelection(docX, docY, fingerGrabReach())) {
                drawingPointerId = id
                grabSelection(docX, docY)
                tapCandidate = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            if (fingerIds[0] < 0) {
                tapPointerId = id
                tapDownX = event.getX(index)
                tapDownY = event.getY(index)
                tapDownTime = event.eventTime
                tapCandidate = true
                beginFingers(event.eventTime)
            } else {
                // Drugi palec to już chwyt kartki, nie stuknięcie.
                tapCandidate = false
            }
            if (desk && !panStarted) deskGesture = true
            rememberFinger(id, event.getX(index), event.getY(index), event)
            return true
        }

        when {
            stylusEraser || tool.isEraser -> {
                drawingPointerId = id
                erasing = true
                erasingWhole = tool == EditorTool.ERASER_STROKE && !stylusEraser
                eraserX = docX
                eraserY = docY
                eraserReach.start(event.getX(index), event.getY(index), event.eventTime)
                eraserRadiusNow = settings.eraserRadius
                erase(docX, docY, erasingWhole, eraserRadiusNow)
                invalidate()
            }

            tool == EditorTool.SHAPES -> {
                val page = nearestPage(docY)
                if (page < 0) return true
                drawingPointerId = id
                draftPage = page
                shapeDragging = true
                shapeStartX = docX
                shapeStartY = docY - topEdge(page)
                shapeLastX = shapeStartX
                shapeLastY = shapeStartY
                draftTemplate = ShapeElement(
                    id = "",
                    kind = shapeSettings.kind,
                    x = shapeStartX,
                    y = shapeStartY,
                    width = 0f,
                    height = 0f,
                    color = shapeSettings.color,
                    strokeWidth = shapeSettings.strokeWidth,
                    fill = shapeSettings.fill,
                    opacity = shapeSettings.opacity,
                )
                draft = null
                // Bez tego system pakuje zdarzenia rysika i podgląd skacze.
                requestUnbufferedDispatch(event)
            }

            tool == EditorTool.LASSO -> {
                drawingPointerId = id
                val reach = if (stylus) SELECTION_REACH else fingerGrabReach()
                if (hasSelection && inSelection(docX, docY, reach)) {
                    grabSelection(docX, docY)
                } else {
                    lasso.clear()
                    lasso += docX
                    lasso += docY
                    // Pasek zaznaczenia pod spodem ma zniknąć razem z ramką,
                    // a nie wycinać czy usuwać kresek, których już nie widać.
                    if (hasSelection) listener?.selectionCleared()
                    selected = emptyList()
                    selectedObjects = emptySet()
                }
            }

            tool.writes -> {
                drawingPointerId = id
                penBrush = when (tool) {
                    EditorTool.HIGHLIGHTER -> Brushes.highlighter(
                        settings.highlighterColor,
                        settings.highlighterWidth,
                        settings.highlighterOpacity,
                    )
                    else -> Brushes.forTool(
                        settings.penKind,
                        settings.penColor,
                        settings.penWidth,
                        settings.penOpacity,
                    )
                }
                wetTool = tool
                penDown = true
                penPrevX = Float.NaN
                penPrevY = Float.NaN
                // Rysik przyłożony do biurka obok kartki nie stawia kreski.
                // Ta zacznie się na brzegu, jeśli ręka wjedzie na kartkę.
                followPen(event, index)
                // Without this the system batches stylus events and the stroke loses points.
                requestUnbufferedDispatch(event)
                invalidate()
            }
        }
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    private fun onMove(event: MotionEvent): Boolean {
        if (drawingPointerId >= 0) {
            val index = event.findPointerIndex(drawingPointerId)
            if (index < 0) return true

            val docPoint = toDoc(event.getX(index), event.getY(index))
            val docX = docPoint[0]
            val docY = docPoint[1]

            when {
                penDown -> {
                    followPen(event, index)
                    invalidate()
                }

                shapeDragging -> {
                    shapeLastX = docX
                    shapeLastY = docY - topEdge(draftPage)
                    updateDraft(event)
                    invalidate()
                }

                movingSelection -> {
                    dragX += docX - lastX
                    dragY += docY - lastY
                    lastX = docX
                    lastY = docY
                    if (selectedObjects.isNotEmpty()) listener?.selectionDragging(dragX, dragY)
                    invalidate()
                }

                tool == EditorTool.LASSO && !erasing -> {
                    lasso += docX
                    lasso += docY
                    invalidate()
                }

                erasing -> {
                    // Eraser. Wipe along the way, not only where the finger is now.
                    trackEraserSpeed(event, index)
                    val radius = eraserRadiusNow
                    val steps = max(
                        1,
                        (hypot(docX - eraserX, docY - eraserY) / (radius / 2f)).toInt(),
                    )
                    for (i in 1..steps) {
                        val t = i / steps.toFloat()
                        erase(
                            eraserX + (docX - eraserX) * t,
                            eraserY + (docY - eraserY) * t,
                            erasingWhole,
                            radius,
                        )
                    }
                    eraserX = docX
                    eraserY = docY
                    invalidate()
                }
            }
            return true
        }

        if (fingerIds[0] >= 0) {
            panAndZoom(event)
            return true
        }
        return true
    }

    private fun onUp(event: MotionEvent, index: Int, id: Int): Boolean {
        // Palec od proporcji 1:1 puszczony przed rysikiem: kształt wraca do
        // swobodnych boków, ale rysowanie trwa dalej.
        if (id == squareFinger) {
            squareFinger = -1
            if (shapeDragging) {
                updateDraft(event)
                invalidate()
            }
        }

        if (id == drawingPointerId) {
            if (penDown) {
                followPen(event, index)
                finishWetStroke()
                penDown = false
                penBrush = null
            } else if (shapeDragging) {
                finishShape()
            } else if (movingSelection) {
                dropSelection()
            } else if (erasing) {
                finishErasing()
            } else if (tool == EditorTool.LASSO && lasso.size >= 6 && !lassoIsTap()) {
                val page = nearestPage(lasso[1])
                if (page >= 0) {
                    val top = topEdge(page)
                    val local = ArrayList<Float>(lasso.size)
                    for (i in lasso.indices) {
                        local += if (i % 2 == 0) lasso[i] else lasso[i] - top
                    }
                    listener?.lassoFinished(page, local)
                }
                lasso.clear()
                invalidate()
            } else if (tool == EditorTool.LASSO) {
                // Stuknięcie zamiast obrysu: bierze kształt spod rysika.
                if (lasso.size >= 2) selectShapeAt(lasso[0], lasso[1])
                lasso.clear()
                invalidate()
            }
            drawingPointerId = -1
        }

        if (tapPointerId == id) {
            val upIndex = event.findPointerIndex(id).let { if (it < 0) index else it }
            val moved = hypot(event.getX(upIndex) - tapDownX, event.getY(upIndex) - tapDownY)
            if (tapCandidate && moved <= touchSlop &&
                event.eventTime - tapDownTime < TAP_TIMEOUT_MS
            ) {
                val doc = toDoc(event.getX(upIndex), event.getY(upIndex))
                dispatchTap(doc[0], doc[1])
            }
            tapCandidate = false
            tapPointerId = -1
        }

        forgetFinger(id)

        // Środek gestu wraca na palec, który został. Bez tego następny ruch
        // liczył się od punktu między palcami i kartka skakała o pół rozstawu.
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && fingerIds[0] >= 0) {
            val left = event.findPointerIndex(fingerIds[0])
            if (left >= 0) {
                lastCenterX = event.getX(left)
                lastCenterY = event.getY(left)
            }
        }

        if (event.actionMasked == MotionEvent.ACTION_UP) {
            stylusDown = false
            dropFingers()
        }
        return true
    }

    // Kształty

    private fun updateDraft(event: MotionEvent) {
        val template = draftTemplate ?: return
        draft = ShapeGeometry.fitTo(
            shape = template,
            startX = shapeStartX,
            startY = shapeStartY,
            endX = shapeLastX,
            endY = shapeLastY,
            square = squareWanted(event),
        )
    }

    private fun squareWanted(event: MotionEvent): Boolean =
        shapeSquareLocked ||
            squareFinger >= 0 ||
            (event.metaState and KeyEvent.META_SHIFT_ON) != 0

    /** Największe dotknięcie, które jeszcze uchodzi za opuszek, a nie za dłoń. */
    private fun fingertipReach(): Float = resources.displayMetrics.density * FINGERTIP_DP

    private fun finishShape() {
        val page = draftPage
        val shape = draft
        val startX = shapeStartX
        val startY = shapeStartY
        dropDraft()
        invalidate()
        if (page < 0) return

        if (shape != null && ShapeGeometry.bigEnough(shape)) {
            listener?.shapeDrawn(page, shape)
            return
        }
        // Przeciągnięcie krótsze niż stuknięcie: zamiast stawiać kropkę,
        // bierzemy kształt leżący pod rysikiem.
        listener?.shapeTapped(page, shapeAt(page, startX, startY)?.id)
    }

    private fun dropDraft() {
        draft = null
        draftTemplate = null
        draftPage = -1
        shapeDragging = false
        squareFinger = -1
    }

    /** Stuknięcie w kartkę: bierze kształt pod ręką albo odkłada zaznaczony. */
    private fun selectShapeAt(docX: Float, docY: Float) {
        val page = nearestPage(docY)
        if (page < 0) return
        val localY = docY - topEdge(page)
        // Pole tekstowe leży nad kształtami, więc łapie stuknięcie pierwsze.
        // To także jedyna droga do edycji pola, gdy palec rysuje.
        val text = textAt(page, docX, localY)
        if (text != null) {
            listener?.textTapped(page, text.id)
            return
        }
        listener?.shapeTapped(page, shapeAt(page, docX, localY)?.id)
    }

    private fun textAt(page: Int, localX: Float, localY: Float): TextBoxElement? {
        val onScreen = pages.firstOrNull { it.index == page } ?: return null
        // Ostatnie na spisie leży na wierzchu - tak jak przy rysowaniu.
        return onScreen.texts.lastOrNull {
            localX >= it.x && localX <= it.x + it.width &&
                localY >= it.y && localY <= it.y + it.height
        }
    }

    private fun shapeAt(page: Int, localX: Float, localY: Float): ShapeElement? {
        val onScreen = pages.firstOrNull { it.index == page } ?: return null
        // Ostatni na spisie leży na wierzchu - tak jak przy rysowaniu.
        return onScreen.shapes.lastOrNull {
            ShapeGeometry.hits(it, localX, localY, TAP_REACH / zoom)
        }
    }

    /** Obrys lassa krótszy niż drgnięcie ręki to stuknięcie, nie zaznaczanie. */
    private fun lassoIsTap(): Boolean {
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < lasso.size) {
            minX = kotlin.math.min(minX, lasso[i])
            maxX = max(maxX, lasso[i])
            minY = kotlin.math.min(minY, lasso[i + 1])
            maxY = max(maxY, lasso[i + 1])
            i += 2
        }
        return hypot(maxX - minX, maxY - minY) * zoom <= touchSlop
    }

    private fun dispatchTap(docX: Float, docY: Float) {
        val page = pageAt(docX, docY)
        if (page >= 0) {
            val localY = docY - topEdge(page)
            // Pole tekstowe rysuje się nad kartką, więc łapie stuknięcie pierwsze.
            val text = textAt(page, docX, localY)
            if (text != null) {
                listener?.textTapped(page, text.id)
                return
            }
            // Kształt leży nad zdjęciem, więc pierwszy łapie stuknięcie.
            val shape = shapeAt(page, docX, localY)
            if (shape != null) {
                listener?.shapeTapped(page, shape.id)
                return
            }
            val onScreen = pages.firstOrNull { it.index == page }
            // Ostatnie na spisie leży na wierzchu - tak jak przy rysowaniu.
            val image = onScreen?.images?.lastOrNull { image ->
                docX >= image.x && docX <= image.x + image.width &&
                    localY >= image.y && localY <= image.y + image.height
            }
            if (image != null) {
                listener?.imageTapped(page, image.id)
                return
            }
        }
        listener?.emptyAreaTapped()
    }

    private fun cancel(time: Long) {
        undoPalmPan(time)
        stylusDown = false
        dropWetStroke()
        dropDraft()
        // To, co gumka już starła, zostaje starte - niech trafi do historii.
        if (erasing) finishErasing()
        drawingPointerId = -1
        // Przerwany chwyt niczego nie przesuwa: kreski wracają na miejsce.
        if (movingSelection) {
            movingSelection = false
            clearDrag()
            listener?.selectionDragging(0f, 0f)
        }
        lasso.clear()
        dropFingers()
        eraserX = Float.NaN
        eraserY = Float.NaN
        invalidate()
    }

    /** Porzuca to, co właśnie rysował palec, i zostawia ekran gotowy na przesuwanie. */
    private fun abandonStroke() {
        dropWetStroke()
        dropDraft()
        drawingPointerId = -1
        if (movingSelection) dropSelection()
        if (lasso.isNotEmpty()) lasso.clear()
        if (erasing) finishErasing()
        invalidate()
    }

    /** Koniec ścierania: kółko gumki znika, a starcie idzie do historii jednym krokiem. */
    private fun finishErasing() {
        erasing = false
        erasingWhole = false
        eraserX = Float.NaN
        eraserY = Float.NaN
        listener?.eraserFinished()
        invalidate()
    }

    private fun grabSelection(docX: Float, docY: Float) {
        movingSelection = true
        lastX = docX
        lastY = docY
        dragX = 0f
        dragY = 0f
        dragDropped = false
        draggedIds.clear()
        selected.mapTo(draggedIds) { it.id }
        draggedIds += selectedObjects
        rebuildStrokes()
    }

    private fun dropSelection() {
        movingSelection = false
        dragDropped = true
        if (listener?.selectionDropped(dragX, dragY) != true) clearDrag()
    }

    private fun forgetDrag() {
        draggedIds.clear()
        dragMeshes = emptyList()
        dragX = 0f
        dragY = 0f
        dragDropped = false
    }

    private fun clearDrag() {
        forgetDrag()
        rebuildStrokes()
        invalidate()
    }

    private fun rejectPalm(event: MotionEvent): Boolean {
        if (stylusDown) return true
        return event.eventTime - lastStylusTime < PALM_REJECT_MS
    }

    /** Pierwszy palec na ekranie: zapamiętuje widok, do którego wróci dłoń. */
    private fun beginFingers(time: Long) {
        panStarted = false
        deskGesture = false
        viewBeforeX = offsetX
        viewBeforeY = offsetY
        viewBeforeZoom = zoom
        fingersDownTime = time
    }

    /** Rysik dotarł do ekranu: palce to była dłoń i przestają działać. */
    private fun stylusArrived(time: Long) {
        if (fingerIds[0] < 0) return
        undoPalmPan(time)
        tapCandidate = false
        dropFingers()
    }

    /** Cofa przesunięcie, jeśli ledwie się zaczęło - długi gest był zamierzony. */
    private fun undoPalmPan(time: Long) {
        if (!panStarted || time - fingersDownTime >= PALM_UNDO_MS) return
        offsetX = viewBeforeX
        offsetY = viewBeforeY
        zoom = viewBeforeZoom
        refreshMatrices()
        invalidate()
        listener?.viewChanged(offsetX, offsetY, zoom)
    }

    private fun onDesk(docX: Float, docY: Float): Boolean {
        val last = pages.lastOrNull() ?: return false
        val bottom = topEdge(last.index) + last.height
        val pageWidth = pages.getOrNull(nearestPage(docY))?.width ?: last.width
        // Kartka zepchnięta z ekranu musi dać się przyciągnąć z powrotem,
        // a innego miejsca do chwycenia wtedy nie ma.
        val reachable = DeskBounds.sheetReachable(
            offsetX,
            offsetY,
            width / zoom,
            height / zoom,
            pageWidth,
            bottom,
            resources.displayMetrics.density * SHEET_REACH_DP / zoom,
        )
        return reachable && DeskBounds.isDesk(docX, docY, pageWidth, bottom)
    }

    private fun rememberFinger(id: Int, x: Float, y: Float, event: MotionEvent) {
        if (fingerIds[0] < 0) {
            fingerIds[0] = id
            fingerStarts[0][0] = x
            fingerStarts[0][1] = y
            lastCenterX = x
            lastCenterY = y
            lastSpan = 0f
        } else if (fingerIds[1] < 0 && fingerIds[0] != id) {
            fingerIds[1] = id
            fingerStarts[1][0] = x
            fingerStarts[1][1] = y
            refreshFingerCenter(event)
        }
    }

    private fun forgetFinger(id: Int) {
        if (fingerIds[0] == id) {
            fingerIds[0] = fingerIds[1].also { fingerIds[1] = -1 }
            fingerStarts[1].copyInto(fingerStarts[0])
        }
        if (fingerIds[1] == id) fingerIds[1] = -1
        lastSpan = 0f
    }

    private fun dropFingers() {
        fingerIds[0] = -1
        fingerIds[1] = -1
        lastSpan = 0f
        panStarted = false
        deskGesture = false
    }

    private fun refreshFingerCenter(event: MotionEvent) {
        val i1 = event.findPointerIndex(fingerIds[0])
        val i2 = event.findPointerIndex(fingerIds[1])
        if (i1 < 0 || i2 < 0) return
        lastCenterX = (event.getX(i1) + event.getX(i2)) / 2f
        lastCenterY = (event.getY(i1) + event.getY(i2)) / 2f
        lastSpan = hypot(event.getX(i1) - event.getX(i2), event.getY(i1) - event.getY(i2))
    }

    private fun panAndZoom(event: MotionEvent) {
        val i1 = event.findPointerIndex(fingerIds[0])
        if (i1 < 0) return
        val i2 = if (fingerIds[1] >= 0) event.findPointerIndex(fingerIds[1]) else -1

        if (i2 < 0) {
            if (deskGesture) return
            val dx = event.getX(i1) - lastCenterX
            val dy = event.getY(i1) - lastCenterY
            if (!panStarted) {
                if (hypot(dx, dy) < touchSlop) return
                // Kartka rusza od tego miejsca, bez skoku o sam próg.
                panStarted = true
                lastCenterX = event.getX(i1)
                lastCenterY = event.getY(i1)
                return
            }
            offsetX -= dx / zoom
            offsetY -= dy / zoom
            lastCenterX = event.getX(i1)
            lastCenterY = event.getY(i1)
        } else {
            val centerX = (event.getX(i1) + event.getX(i2)) / 2f
            val centerY = (event.getY(i1) + event.getY(i2)) / 2f
            val span = hypot(event.getX(i1) - event.getX(i2), event.getY(i1) - event.getY(i2))

            if (!panStarted) {
                val started = if (deskGesture) {
                    DeskBounds.isPinch(
                        fingerStarts[0],
                        fingerStarts[1],
                        floatArrayOf(event.getX(i1), event.getY(i1)),
                        floatArrayOf(event.getX(i2), event.getY(i2)),
                        touchSlop.toFloat(),
                        resources.displayMetrics.density * DESK_PINCH_DP,
                    )
                } else {
                    hypot(centerX - lastCenterX, centerY - lastCenterY) >= touchSlop ||
                        abs(span - lastSpan) >= touchSlop
                }
                if (!started) return
                panStarted = true
                deskGesture = false
                lastCenterX = centerX
                lastCenterY = centerY
                lastSpan = span
                return
            }

            if (lastSpan > 0f && span > 0f) {
                val change = span / lastSpan
                val newZoom = (zoom * change).coerceIn(MIN_ZOOM, MAX_ZOOM)
                // Zoom around the point between the fingers so the page does not run away.
                val before = toDoc(centerX, centerY)
                val docX = before[0]
                val docY = before[1]
                zoom = newZoom
                refreshMatrices()
                val after = toDoc(centerX, centerY)
                offsetX += docX - after[0]
                offsetY += docY - after[1]
            }

            offsetX -= (centerX - lastCenterX) / zoom
            offsetY -= (centerY - lastCenterY) / zoom
            lastCenterX = centerX
            lastCenterY = centerY
            lastSpan = span
        }

        clampView()
        refreshMatrices()
        invalidate()
        listener?.viewChanged(offsetX, offsetY, zoom)
    }

    private fun clampView() {
        val last = pages.lastOrNull() ?: return
        val totalHeight = topEdge(last.index) + last.height
        val slackY = height / zoom * 0.5f
        offsetX = DeskBounds.clampX(offsetX, last.width, width.toFloat(), zoom)
        offsetY = offsetY.coerceIn(-slackY, totalHeight + slackY)
    }

    /**
     * Czy punkt dokumentu leży w ramce zaznaczenia albo tuż przy niej -
     * [reach] w jednostkach kartki.
     */
    private fun inSelection(docX: Float, docY: Float, reach: Float): Boolean {
        if (!hasSelection || selectionPage !in pages.indices) return false
        val box = selectionBounds() ?: return false
        val top = topEdge(selectionPage)
        return box.expanded(reach).contains(docX, docY - top)
    }

    /**
     * Ramka całego zaznaczenia w układzie jego strony: kreski razem ze
     * zdjęciami, polami i kształtami złapanymi tym samym obrysem.
     */
    private fun selectionBounds(): Rect? {
        val page = pages.getOrNull(selectionPage)
        val objects = if (page == null || selectedObjects.isEmpty()) {
            emptyList()
        } else {
            PageObjects.bounds(page.images, page.texts, page.shapes, selectedObjects)
        }
        return PageObjects.union(listOfNotNull(Strokes.bounds(selected)) + objects)
    }

    /*
      Opuszek jest grubszy niż grot rysika, a małe zaznaczenie przy małym
      przybliżeniu ma na ekranie parę punktów. Palec łapie więc ramkę z zapasem
      liczonym na ekranie, nie na kartce.
    */
    private fun fingerGrabReach(): Float =
        max(SELECTION_REACH, resources.displayMetrics.density * FINGER_GRAB_DP / zoom)

    private fun erase(docX: Float, docY: Float, wholeStroke: Boolean, radius: Float) {
        val page = nearestPage(docY)
        if (page < 0) return
        val top = topEdge(page)
        listener?.eraserPassed(page, docX, docY - top, radius, wholeStroke)
    }

    /*
      Szybkość ręki ustala, ile gumka wyciera w tym ruchu. Punkty z historii
      zdarzenia idą do pomiaru po kolei - przy spakowanych zdarzeniach sam
      bieżący punkt zawyżałby skok między klatkami.
    */
    private fun trackEraserSpeed(event: MotionEvent, index: Int) {
        if (!settings.eraserFollowsSpeed) {
            eraserRadiusNow = settings.eraserRadius
            return
        }
        for (i in 0 until event.historySize) {
            eraserReach.move(
                event.getHistoricalX(index, i),
                event.getHistoricalY(index, i),
                event.getHistoricalEventTime(i),
            )
        }
        eraserReach.move(event.getX(index), event.getY(index), event.eventTime)
        eraserRadiusNow = EraserReach.radius(settings.eraserRadius, eraserReach.scaleAt(event.eventTime))
    }

    // Wet stroke: points go straight into the engine in page coordinates

    /*
      Punkty pisaka z jednego zdarzenia. Każdy sprawdza brzeg kartki: ręka,
      która z niej zjechała, kończy kreskę na brzegu, a ta, która na nią
      wjechała (z biurka albo z sąsiedniej strony), zaczyna od brzegu nową.
      Wcześniej kreska szła dalej po biurku: kartka ją przycinała, więc nie
      było jej widać, a w pliku i tak zostawała.
    */
    private fun followPen(event: MotionEvent, pointerIndex: Int) {
        val toolType = event.getToolType(pointerIndex)
        val type = when (toolType) {
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            else -> InputToolType.TOUCH
        }
        val stylus = toolType == MotionEvent.TOOL_TYPE_STYLUS

        wetBuffer.clear()
        // Zdarzenia przychodzą spakowane: najpierw punkty historyczne, na końcu bieżący.
        for (i in 0..event.historySize) {
            val current = i == event.historySize
            val rawX = if (current) event.getX(pointerIndex) else event.getHistoricalX(pointerIndex, i)
            val rawY = if (current) event.getY(pointerIndex) else event.getHistoricalY(pointerIndex, i)
            val time = if (current) event.eventTime else event.getHistoricalEventTime(i)
            val point = toDoc(rawX, rawY)
            penAt(
                type = type,
                docX = point[0],
                docY = point[1],
                time = time,
                pressure = if (stylus) {
                    val raw = if (current) {
                        event.getPressure(pointerIndex)
                    } else {
                        event.getHistoricalPressure(pointerIndex, i)
                    }
                    raw.coerceIn(0f, 1f)
                } else {
                    StrokeInput.NO_PRESSURE
                },
                tilt = if (stylus) {
                    val raw = if (current) {
                        event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
                    } else {
                        event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, i)
                    }
                    raw.coerceIn(0f, (Math.PI / 2).toFloat())
                } else {
                    StrokeInput.NO_TILT
                },
                orientation = if (stylus) {
                    val raw = if (current) {
                        event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
                    } else {
                        event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, i)
                    }
                    // MotionEvent liczy od „góry" w [-PI, PI], silnik od „lewej" w [0, 2PI).
                    (raw + 2.5f * Math.PI.toFloat()).mod(2f * Math.PI.toFloat())
                } else {
                    StrokeInput.NO_ORIENTATION
                },
            )
        }
        flushWet(event.eventTime)
    }

    /** Jeden punkt pisaka w układzie dokumentu. */
    private fun penAt(
        type: InputToolType,
        docX: Float,
        docY: Float,
        time: Long,
        pressure: Float,
        tilt: Float,
        orientation: Float,
    ) {
        val prevX = penPrevX
        val prevY = penPrevY
        val prevTime = penPrevTime
        penPrevX = docX
        penPrevY = docY
        penPrevTime = time

        if (wet != null) {
            val page = wetPage
            val sheet = pages.getOrNull(page)
            val top = topEdge(page)
            val y = docY - top
            if (sheet == null || PageEdge.inside(docX, y, sheet.width, sheet.height)) {
                addWetPoint(type, docX, y, time, pressure, tilt, orientation)
                return
            }
            // Ręka zjechała z kartki: kreska kończy się na brzegu.
            val fromY = prevY - top
            val t = PageEdge.exit(prevX, fromY, docX, y, sheet.width, sheet.height)
            val edgeX = between(prevX, docX, t)
            val edgeY = between(fromY, y, t)
            val edgeTime = between(prevTime, time, t)
            addWetPoint(type, edgeX, edgeY, edgeTime, pressure, tilt, orientation)
            flushWet(edgeTime)
            finishWetStroke()
        }

        // Poza kartką atramentu nie ma. Ten sam punkt mógł już jednak trafić
        // na sąsiednią stronę - wtedy kreska zaczyna się na niej.
        val page = pageAt(docX, docY)
        val sheet = pages.getOrNull(page) ?: return
        val top = topEdge(page)
        val y = docY - top
        var startX = docX
        var startY = y
        var startTime = time
        if (!prevX.isNaN()) {
            // Wjazd na kartkę: kreska zaczyna się na brzegu, a nie dopiero
            // w pierwszym punkcie, który na nią trafił.
            val fromY = prevY - top
            val t = PageEdge.exit(docX, y, prevX, fromY, sheet.width, sheet.height)
            startX = between(docX, prevX, t)
            startY = between(y, fromY, t)
            startTime = between(time, prevTime, t)
        }
        startWet(page, startTime)
        if (wet == null) return
        if (startX != docX || startY != y) {
            addWetPoint(type, startX, startY, startTime, pressure, tilt, orientation)
        }
        addWetPoint(type, docX, y, time, pressure, tilt, orientation)
    }

    private fun startWet(page: Int, time: Long) {
        val brush = penBrush ?: return
        val stroke = InProgressStroke()
        stroke.start(brush)
        wet = stroke
        wetPage = page
        wetStartTime = time
        wetBuffer.clear()
    }

    private fun addWetPoint(
        type: InputToolType,
        x: Float,
        y: Float,
        time: Long,
        pressure: Float,
        tilt: Float,
        orientation: Float,
    ) {
        if (wet == null) return
        // Punkt, którego silnik nie przyjmie (czas stoi, duplikat), kosztuje
        // tylko ten punkt, nie całą kreskę.
        runCatching {
            wetBuffer.add(
                type = type,
                x = x,
                y = y,
                elapsedTimeMillis = (time - wetStartTime).coerceAtLeast(0L),
                pressure = pressure,
                tiltRadians = tilt,
                orientationRadians = orientation,
            )
        }
    }

    /** Oddaje silnikowi punkty zebrane dla mokrej kreski. */
    private fun flushWet(time: Long) {
        val stroke = wet
        if (stroke != null) {
            runCatching {
                stroke.enqueueInputs(wetBuffer, ImmutableStrokeInputBatch.EMPTY)
                stroke.updateShape((time - wetStartTime).coerceAtLeast(0L))
            }
        }
        wetBuffer.clear()
    }

    private fun between(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    private fun between(from: Long, to: Long, t: Float): Long = from + ((to - from) * t).toLong()

    private fun finishWetStroke() {
        val stroke = wet ?: return
        wet = null
        val page = wetPage
        wetPage = -1
        invalidate()

        val engineStroke = runCatching {
            stroke.finishInput()
            stroke.updateShape()
            stroke.toImmutable()
        }.getOrNull() ?: return
        if (engineStroke.inputs.size == 0) return

        var model = Strokes.toModel(engineStroke, settings.toInkTool(wetTool))
        // Linijka i kształty: otwarta kreska prostuje się, zamknięta staje się
        // kołem, trójkątem albo prostokątem.
        if (wetTool == EditorTool.RULER) model = Shapes.snap(model)
        // Do pliku idzie kreska bez punktów, które niczego w niej nie zmieniają -
        // dopiero po rozpoznaniu kształtu, żeby rozpoznawanie widziało całą rękę.
        listener?.strokeFinished(page, Strokes.thinned(model))
    }

    private fun dropWetStroke() {
        wet = null
        wetPage = -1
        wetBuffer.clear()
        penDown = false
        penBrush = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }

    companion object {
        const val TAP_TIMEOUT_MS = 400L

        /*
          Przyciski na boku rysika. S Pen i rysiki USI zgłaszają BUTTON_STYLUS_*;
          część sterowników podaje ten sam przycisk jako drugi przycisk myszy.
        */
        private const val SIDE_BUTTONS = MotionEvent.BUTTON_STYLUS_PRIMARY or
            MotionEvent.BUTTON_STYLUS_SECONDARY or
            MotionEvent.BUTTON_SECONDARY

        /** Zapas wokół kształtu przy stukaniu, w punktach ekranu. */
        const val TAP_REACH = 12f

        /** Dotknięcie szersze niż tyle to dłoń, nie opuszek. */
        const val FINGERTIP_DP = 45f

        /** Zapas wokół zaznaczenia, w którym rysik je chwyta, w jednostkach kartki. */
        const val SELECTION_REACH = 10f

        /** To samo dla palca, w punktach ekranu. */
        const val FINGER_GRAB_DP = 20f

        /** Krycie podbarwienia wnętrza ramki zaznaczenia (0-255). */
        const val SELECTION_FILL_ALPHA = 28

        const val PAGE_GAP = 24f
        const val DESK_MARGIN = 24f
        const val LINE_SPACING = 28f
        const val GRID_SPACING = 20f
        const val STAVE_SPACING = 9f
        const val STAVE_GAP = 46f
        const val STAVE_MARGIN = 30f
        const val PAGE_MARGIN = 60f
        const val MIN_ZOOM = 0.25f
        const val MAX_ZOOM = 8f

        const val PALM_REJECT_MS = 400L

        /** Przez tyle od położenia palców rysik cofa to, co zdążyły przesunąć. */
        const val PALM_UNDO_MS = 700L

        /** O tyle musi się zmienić rozstaw palców, żeby szczypanie ruszyło z biurka. */
        const val DESK_PINCH_DP = 48f

        /** Tyle kartki musi być widać, żeby biurko przestało przesuwać widok. */
        const val SHEET_REACH_DP = 48f
    }
}
