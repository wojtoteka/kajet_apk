package wojtoteka.ovh.kajet.editor.handwriting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wojtoteka.ovh.kajet.core.awaria.failureHandler
import wojtoteka.ovh.kajet.core.design.InkPalette
import wojtoteka.ovh.kajet.core.image.Bitmaps
import wojtoteka.ovh.kajet.core.text.words
import android.graphics.Bitmap
import wojtoteka.ovh.kajet.core.model.HandwritingContent
import wojtoteka.ovh.kajet.core.model.ImageElement
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.InkTool
import wojtoteka.ovh.kajet.core.model.NoteFont
import wojtoteka.ovh.kajet.core.model.NotePage
import wojtoteka.ovh.kajet.core.model.PageBackground
import wojtoteka.ovh.kajet.core.model.PageMode
import wojtoteka.ovh.kajet.core.model.ShapeElement
import wojtoteka.ovh.kajet.core.model.ShapeKind
import wojtoteka.ovh.kajet.core.model.TextBoxElement
import wojtoteka.ovh.kajet.editor.NoteViewModel
import wojtoteka.ovh.kajet.editor.Change
import wojtoteka.ovh.kajet.editor.CompoundChange
import wojtoteka.ovh.kajet.editor.StrokeChange
import wojtoteka.ovh.kajet.editor.FieldChange
import wojtoteka.ovh.kajet.editor.ImageChange
import wojtoteka.ovh.kajet.editor.PageChange
import wojtoteka.ovh.kajet.editor.ShapeChange
import wojtoteka.ovh.kajet.editor.SheetChange
import wojtoteka.ovh.kajet.editor.page
import wojtoteka.ovh.kajet.editor.withPage
import wojtoteka.ovh.kajet.ink.PageObjects
import wojtoteka.ovh.kajet.ink.Strokes
import wojtoteka.ovh.kajet.ink.EditorTool
import wojtoteka.ovh.kajet.ink.Brushes
import wojtoteka.ovh.kajet.ink.PenSettings
import wojtoteka.ovh.kajet.ink.ShapeGeometry
import wojtoteka.ovh.kajet.ink.ShapeSettings
import wojtoteka.ovh.kajet.ink.StrokeCanvas
import wojtoteka.ovh.kajet.storage.SettingsStore
import wojtoteka.ovh.kajet.storage.LibraryRepository
import wojtoteka.ovh.kajet.storage.FingerBehavior
import wojtoteka.ovh.kajet.storage.RememberedPen
import wojtoteka.ovh.kajet.storage.RememberedShape
import java.util.UUID

class HandwritingViewModel(
    private val repo: LibraryRepository,
    settings: SettingsStore,
    path: String,
    inkColor: Int,
    highlighterColor: Int,
    rememberedPens: RememberedPen = RememberedPen(),
    rememberedShapes: RememberedShape = RememberedShape(),
    fingerBehavior: FingerBehavior = FingerBehavior.SCROLL,
) : NoteViewModel(repo, settings, path) {

    /*
      Pisak, kształt i palec biorą się ze snapshotu, który Kajet już ma
      (ekran startowy czeka na DataStore). Gdyby tu wstawić domyślne wartości
      i dograć zapamiętane w tle, pierwsza klatka pokazałaby zły przycisk,
      a pierwsze pociągnięcie poszłoby niewłaściwym narzędziem.
    */
    private val _tool = MutableStateFlow(toolFrom(rememberedPens))
    val tool: StateFlow<EditorTool> = _tool.asStateFlow()

    private val _pens = MutableStateFlow(
        pensFrom(rememberedPens, inkColor, highlighterColor),
    )
    val pens: StateFlow<PenSettings> = _pens.asStateFlow()

    private val _fingerDraws = MutableStateFlow(fingerBehavior == FingerBehavior.DRAW)
    val fingerDraws: StateFlow<Boolean> = _fingerDraws.asStateFlow()

    fun toggleFinger() {
        val next = !_fingerDraws.value
        _fingerDraws.value = next
        viewModelScope.launch {
            runCatching {
                withContext(NonCancellable) {
                    settings.setFingerBehavior(
                        if (next) FingerBehavior.DRAW else FingerBehavior.SCROLL,
                    )
                }
            }
        }
    }

    private fun updatePen(transform: (PenSettings) -> PenSettings) {
        val next = transform(_pens.value)
        _pens.value = next
        viewModelScope.launch {
            runCatching {
                withContext(NonCancellable) {
                    settings.setPen(
                        RememberedPen(tool = next.penKind.name, color = next.penColor, width = next.penWidth, opacity = next.penOpacity,
                            highlighterColor = next.highlighterColor,
                            highlighterWidth = next.highlighterWidth,
                            highlighterOpacity = next.highlighterOpacity,
                            eraserRadius = next.eraserRadius,
                            eraserFollowsSpeed = next.eraserFollowsSpeed,
                        ),
                    )
                }
            }
        }
    }

    private val _selected = MutableStateFlow<List<InkStroke>>(emptyList())
    val selected: StateFlow<List<InkStroke>> = _selected.asStateFlow()

    /**
     * Zdjęcia, pola tekstowe i kształty złapane lassem razem z kreskami -
     * po id, na tej samej stronie co kreski ([selectionPage]).
     */
    private val _selectedObjects = MutableStateFlow<Set<String>>(emptySet())
    val selectedObjects: StateFlow<Set<String>> = _selectedObjects.asStateFlow()

    private val _selectionPage = MutableStateFlow(-1)
    val selectionPage: StateFlow<Int> = _selectionPage.asStateFlow()

    private val _editedBox = MutableStateFlow<String?>(null)
    val editedBox: StateFlow<String?> = _editedBox.asStateFlow()

    // Zbieranie jednego pociągnięcia gumki
    private var sweep: EraserSweep? = null

    fun selectTool(next: EditorTool) {
        _tool.value = next
        if (next != EditorTool.LASSO) deselect()
        // Kształt zostaje wzięty tylko przy narzędziach, które umieją go ruszyć.
        if (next != EditorTool.SHAPES && next != EditorTool.LASSO) selectShape(null)
    }

    fun setPenKind(kind: InkTool) = updatePen { it.copy(penKind = kind) }

    /**
     * Sama barwa pisma. Do spisu „twoich kolorów" nie trafia od razu:
     * tęcza w oknie koloru woła to przy każdym drgnięciu palca, więc jedno
     * dobranie barwy zapychało cały spis odcieniami mijanymi po drodze.
     * Zapamiętuje dopiero [rememberColor], wołane po zamknięciu okna.
     */
    fun setPenColor(argb: Int) {
        updatePen { it.copy(penColor = argb) }
    }

    fun setPenWidth(width: Float) = updatePen {
        it.copy(penWidth = width.coerceIn(Brushes.MIN_WIDTH, Brushes.MAX_WIDTH))
    }

    fun setPenOpacity(opacity: Float) = updatePen {
        it.copy(penOpacity = opacity.coerceIn(0.05f, 1f))
    }

    /** Jak [setPenColor] - zapamiętanie barwy zostawiamy na zamknięcie okna. */
    fun setHighlighterColor(argb: Int) {
        updatePen { it.copy(highlighterColor = argb) }
    }

    fun setHighlighterWidth(width: Float) = updatePen {
        it.copy(highlighterWidth = width.coerceIn(Brushes.MIN_WIDTH, Brushes.MAX_WIDTH))
    }

    fun setHighlighterOpacity(opacity: Float) = updatePen {
        it.copy(highlighterOpacity = opacity.coerceIn(0.05f, 1f))
    }

    fun setEraserRadius(radius: Float) = updatePen {
        it.copy(eraserRadius = radius.coerceIn(2f, 80f))
    }

    fun toggleEraserFollowsSpeed() = updatePen {
        it.copy(eraserFollowsSpeed = !it.eraserFollowsSpeed)
    }

    // Kreski

    fun addStroke(page: Int, stroke: InkStroke) {
        perform(StrokeChange(page = page, added = listOf(stroke)))
        growIfNeeded(page)
    }

    /**
     * Dokłada stronę (albo wydłuża kartkę), gdy pismo dochodzi do dołu
     * ostatniej. [reaching] - dół tego, co właśnie przyjechało na stronę
     * razem z kreskami (przeciągnięte albo wklejone zdjęcie czy pole).
     */
    private fun growIfNeeded(page: Int, reaching: Float? = null) {
        val document = document.value ?: return
        val handwriting = document.handwriting ?: return
        if (page != handwriting.pages.lastIndex) return
        val sheet = handwriting.pages[page]
        val lowestInk = sheet.strokes.maxOfOrNull { it.bounds().bottom }
        val lowestShape = sheet.shapes.maxOfOrNull { ShapeGeometry.bounds(it).bottom }
        val lowest = listOfNotNull(lowestInk, lowestShape, reaching).maxOrNull() ?: return
        if (lowest < sheet.height - GROW_THRESHOLD) return

        val pages = handwriting.pages.toMutableList()
        if (handwriting.pageMode == PageMode.SCROLL) {
            pages[page] = sheet.copy(height = sheet.height + NotePage.SCROLL_STEP)
        } else {
            pages += NotePage(
                id = UUID.randomUUID().toString(),
                width = sheet.width,
                height = sheet.height,
            )
        }
        // Kartka dorosła sama, więc cofa się razem z tym, co ją wydłużyło.
        // Osobny krok wyglądał jak „Cofnij", które nic nie robi.
        performWithLast(PageChange(before = handwriting.pages, after = pages))
    }

    fun addPage() {
        val handwriting = document.value?.handwriting ?: return
        val last = handwriting.pages.lastOrNull()
        val pages = handwriting.pages + NotePage(
            id = UUID.randomUUID().toString(),
            width = last?.width ?: NotePage.A4_WIDTH,
            height = last?.height ?: NotePage.A4_HEIGHT,
        )
        perform(PageChange(before = handwriting.pages, after = pages))
    }

    fun removePage(index: Int) {
        val handwriting = document.value?.handwriting ?: return
        if (handwriting.pages.size <= 1) return
        if (index !in handwriting.pages.indices) return
        val pages = handwriting.pages.toMutableList().also { it.removeAt(index) }
        // Zaznaczenie pamięta numer strony. Po skasowaniu strony ten numer
        // wskazywałby w pustkę, a obrys zaznaczenia leci przy rysowaniu kartki.
        deselect()
        perform(PageChange(before = handwriting.pages, after = pages))
    }

    fun setBackground(background: PageBackground) = changeSheet { it.copy(background = background) }

    fun setPageMode(mode: PageMode) {
        // Strony się sklejają albo rozcinają, więc numer strony zapamiętany
        // przez zaznaczenie przestaje istnieć. Bez tego obrys zaznaczenia
        // sięgał poza spis stron przy rysowaniu.
        deselect()
        changeSheet { PageModes.switched(it, mode) { UUID.randomUUID().toString() } }
    }

    private fun changeSheet(transform: (HandwritingContent) -> HandwritingContent) {
        val before = document.value?.handwriting ?: return
        val after = transform(before)
        if (after != before) perform(SheetChange(before, after))
    }

    // Gumka

    fun erase(page: Int, x: Float, y: Float, radius: Float, wholeStroke: Boolean) {
        // Kształt jest obiektem: gumka do całej kreski kasuje go w całości,
        // zwykła gumka go nie tyka, bo obiektu nie da się przeciąć w połowie.
        if (wholeStroke) eraseShapes(page, x, y, radius)

        val sheet = document.value?.page(page) ?: return
        if (sweep?.page != page) {
            flushPending()
            sweep = EraserSweep(page, sheet.strokes)
        }

        val removed = mutableListOf<Pair<Int, InkStroke>>()
        val added = mutableListOf<InkStroke>()

        sheet.strokes.forEachIndexed { index, stroke ->
            if (!Strokes.hitsCircle(stroke, x, y, radius)) return@forEachIndexed
            removed += index to stroke
            if (!wholeStroke) {
                added += Strokes.cutFragment(stroke, x, y, radius)
            }
        }
        if (removed.isEmpty()) return

        // Zmieniamy dokument od razu, żeby gumka reagowała pod palcem,
        // ale do historii wpisujemy dopiero całe pociągnięcie.
        editWithoutHistory { StrokeChange(page, removed, added).applyTo(it) }
        sweep?.cut(removed.map { it.second }, added)
    }

    private fun eraseShapes(page: Int, x: Float, y: Float, radius: Float) {
        val sheet = document.value?.page(page) ?: return
        if (sheet.shapes.isEmpty()) return
        val left = sheet.shapes.filterNot { ShapeGeometry.hits(it, x, y, radius) }
        if (left.size == sheet.shapes.size) return
        val gone = sheet.shapes.filterNot { kept -> left.any { it.id == kept.id } }
        perform(ShapeChange(page, sheet.shapes, left))
        if (gone.any { it.id == _selectedShape.value }) _selectedShape.value = null
    }

    fun eraseFinished() = flushPending()

    private fun flushPending() {
        val change = sweep?.change()
        sweep = null
        if (change == null || readOnly.value) return
        history.record(change)
        refreshButtons()
    }

    // Lasso

    fun selectWithLasso(page: Int, polygon: List<Float>) {
        val sheet = document.value?.page(page) ?: return
        val hit = sheet.strokes.filter { Strokes.inLasso(it, polygon) }
        // Zdjęcia, pola i kształty łapią się tą samą miarą co kreski - dotąd
        // zostawały na miejscu, kiedy przeciągało się resztę rysunku.
        val objects = HashSet<String>()
        sheet.images.filter { PageObjects.inLasso(it, polygon) }.mapTo(objects) { it.id }
        sheet.texts.filter { PageObjects.inLasso(it, polygon) }.mapTo(objects) { it.id }
        sheet.shapes.filter { PageObjects.inLasso(it, polygon) }.mapTo(objects) { it.id }
        val any = hit.isNotEmpty() || objects.isNotEmpty()
        _selected.value = hit
        _selectedObjects.value = objects
        _selectionPage.value = if (any) page else -1
        if (any) {
            // Ramka lassa zastępuje wybór pojedynczej rzeczy: pole w trakcie
            // pisania albo zdjęcie z uchwytami ruszałyby się osobno.
            _editedBox.value = null
            _editedImage.value = null
            _selectedShape.value = null
        }
    }

    fun deselect() {
        _selected.value = emptyList()
        _selectedObjects.value = emptySet()
        _selectionPage.value = -1
        _selectedShape.value = null
    }

    /**
     * Zaznaczenie puszczone o ([dx], [dy]) od miejsca startu. W trakcie
     * przeciągania przesuwa je sama kartka. Zwraca false, gdy dokument się
     * nie zmienił.
     */
    fun moveSelection(dx: Float, dy: Float): Boolean {
        val page = _selectionPage.value
        if (page < 0 || readOnly.value || (dx == 0f && dy == 0f)) return false
        val moved = shiftSelection(page, dx, dy) ?: return false
        val settled = settle(page)
        // Przesunięcie i dosunięcie do kartki to jeden ruch ręki,
        // więc i jeden krok cofania.
        history.record(if (settled == null) moved else CompoundChange(listOf(moved, settled)))
        refreshButtons()
        growIfNeeded(_selectionPage.value, reaching = StrokePlacement.outline(selectionNow())?.bottom)
        return true
    }

    private fun selectedStrokeIds(): Set<String> = _selected.value.mapTo(HashSet()) { it.id }

    /**
     * Przesuwa całe zaznaczenie na stronie [page] i zwraca zmianę do historii
     * (już wykonaną), albo null, gdy nie było czego przesunąć.
     */
    private fun shiftSelection(page: Int, dx: Float, dy: Float): Change? {
        val sheet = document.value?.page(page) ?: return null
        val strokeIds = selectedStrokeIds()
        val change = SelectionChanges.shift(page, sheet, strokeIds, _selectedObjects.value, dx, dy)
            ?: return null
        editWithoutHistory { SelectionChanges.inPlace(it, change) }
        _selected.value = document.value?.page(page)?.strokes?.filter { it.id in strokeIds }.orEmpty()
        return change
    }

    /*
      Zaznaczenie puszczone za brzegiem kartki.

      Przeciągnięte w dół albo w górę przez odstęp między stronami przechodzi
      na sąsiednią stronę - inaczej zostawało na starej, tylko poza nią, i
      kartka przycinała je do zera. Wyciągnięte na biurko z boku wraca na
      kartkę. Wykonuje zmianę i ją zwraca albo null, gdy zaznaczenie leży dobrze.
    */
    private fun settle(page: Int): Change? {
        val current = document.value ?: return null
        val handwriting = current.handwriting ?: return null
        val sheets = handwriting.pages.map { Sheet(it.width, it.height) }
        val landing = StrokePlacement.landing(
            StrokePlacement.outline(selectionNow()),
            page,
            sheets,
            StrokeCanvas.PAGE_GAP,
        )
        if (landing.stays) return null
        if (landing.page == page) return shiftSelection(page, landing.dx, landing.dy)

        val strokeIds = selectedStrokeIds()
        val change = SelectionChanges.move(
            current,
            from = page,
            to = landing.page,
            strokeIds = strokeIds,
            objects = _selectedObjects.value,
            dx = landing.dx,
            dy = landing.dy,
        ) ?: return null
        editWithoutHistory { change.applyTo(it) }
        _selected.value = document.value?.page(landing.page)?.strokes?.filter { it.id in strokeIds }.orEmpty()
        _selectionPage.value = landing.page
        return change
    }

    fun deleteSelection() {
        val page = _selectionPage.value
        if (page < 0) return
        val sheet = document.value?.page(page) ?: return
        val change = SelectionChanges.removal(page, sheet, selectedStrokeIds(), _selectedObjects.value) ?: return
        perform(change)
        deselect()
    }

    /**
     * Odkłada samą ramkę lassa - kształt, pole czy zdjęcie wybrane
     * stuknięciem zostają wybrane.
     */
    fun deselectLasso() {
        _selected.value = emptyList()
        _selectedObjects.value = emptySet()
        _selectionPage.value = -1
    }

    // Schowek

    /** Zawartość schowka. Jeden na całą aplikację - wkleja się też w innej notatce. */
    val clipboard: StateFlow<Clip> = StrokeClipboard.clip

    private val pasteSpots = PasteSpots()

    /** Zaznaczenie tak, jak leży teraz w dokumencie, a nie jak je zapamiętano. */
    private fun selectionNow(): Clip {
        val sheet = document.value?.page(_selectionPage.value) ?: return Clip()
        return SelectionChanges.picked(sheet, selectedStrokeIds(), _selectedObjects.value, from = path)
    }

    fun copySelection() {
        val clip = StrokeClipboard.put(selectionNow()) ?: return
        pasteSpots.reset()
        keepImageFiles(clip)
    }

    /**
     * Zawartość plików zdjęć ze schowka. Wczytana od razu, bo wycięte zdjęcie
     * przestaje być w notatce potrzebne i jego plik znika przy jej zamknięciu
     * - a wkleić je trzeba móc także potem, w innej notatce.
     */
    private fun keepImageFiles(clip: Clip) {
        val from = clip.imagesFrom ?: return
        val names = clip.images.map { it.asset }.distinct()
        if (names.isEmpty()) return
        // Wycięte i od razu zamknięte też ma dojechać, stąd NonCancellable.
        viewModelScope.launch(failureHandler("schowek zdjęć")) {
            withContext(NonCancellable) {
                val data = names.mapNotNull { name ->
                    runCatching { repo.readAttachment(from, name) }.getOrNull()?.let { name to it }
                }.toMap()
                StrokeClipboard.addImageData(clip, data)
            }
        }
    }

    /** Kopiuje i usuwa. W notatce tylko do odczytu zostaje samo kopiowanie. */
    fun cutSelection() {
        copySelection()
        if (!readOnly.value) deleteSelection()
    }

    /**
     * Wkleja schowek na stronę [page], środkiem w punkcie ([x], [y]) tej
     * strony - tam, gdzie człowiek właśnie patrzy. Wklejone jest od razu
     * zaznaczone, więc wystarczy przeciągnąć je palcem albo rysikiem na miejsce.
     */
    fun paste(page: Int, x: Float, y: Float) {
        if (readOnly.value) return
        val clip = StrokeClipboard.clip.value
        if (clip.isEmpty) return
        val sheet = document.value?.page(page) ?: return
        val step = pasteSpots.next(page, x, y)
        val placed = StrokePlacement.pasted(clip, x + step, y + step, Sheet(sheet.width, sheet.height))
        if (placed.isEmpty) return
        if (placed.images.isEmpty()) {
            place(page, placed)
            return
        }
        // Zdjęcie dostaje w tej notatce własny plik - także wklejone w tej samej:
        // plik wyciętego znika przy zamknięciu notatki jako nieużywany.
        viewModelScope.launch(failureHandler("wklejanie zdjęć")) {
            val images = placed.images.mapIndexedNotNull { index, image ->
                val data = clip.imageData[image.asset]
                    ?: clip.imagesFrom?.let { from -> runCatching { repo.readAttachment(from, image.asset) }.getOrNull() }
                    ?: return@mapIndexedNotNull null
                val name = runCatching {
                    repo.writeAttachment(
                        notePath = path,
                        name = PastedImage.name(image.asset, index),
                        data = data,
                        mime = PastedImage.mime(image.asset),
                    )
                }.getOrNull() ?: return@mapIndexedNotNull null
                image.copy(asset = name)
            }
            if (images.size < placed.images.size) setError(words.photoSaveFailed)
            place(page, placed.copy(images = images))
        }
    }

    /** Kładzie wklejone na stronie jednym krokiem cofania i zaznacza je. */
    private fun place(page: Int, placed: Clip) {
        val sheet = document.value?.page(page) ?: return
        val change = SelectionChanges.arrival(page, sheet, placed) ?: return
        perform(change)
        _selectedShape.value = null
        _editedBox.value = null
        _editedImage.value = null
        _tool.value = EditorTool.LASSO
        _selected.value = placed.strokes
        _selectedObjects.value = HashSet<String>().apply {
            placed.images.mapTo(this) { it.id }
            placed.texts.mapTo(this) { it.id }
            placed.shapes.mapTo(this) { it.id }
        }
        _selectionPage.value = page
        growIfNeeded(page, reaching = StrokePlacement.outline(placed)?.bottom)
    }

    fun clearClipboard() {
        StrokeClipboard.clear()
        pasteSpots.reset()
    }

    /*
      Cofnięcie przesuwa kreski z powrotem, a zapamiętane zaznaczenie zostawało
      tam, dokąd je przeciągnięto: ramka wisiała w pustym miejscu, a chwyt za
      nią przesuwał kreski, których tam nie było. Po cofnięciu i ponowieniu
      zaznaczenie bierze kreski z dokumentu na nowo.
    */
    override fun undo() {
        super.undo()
        refreshSelection()
        forgetMissing()
    }

    override fun redo() {
        super.redo()
        refreshSelection()
        forgetMissing()
    }

    /** Pole, zdjęcie albo kształt, których po cofnięciu nie ma, nie są już wybrane. */
    private fun forgetMissing() {
        if (currentTextBox() == null) _editedBox.value = null
        if (currentShape() == null) _selectedShape.value = null
        val pages = document.value?.handwriting?.pages.orEmpty()
        if (pages.none { sheet -> sheet.images.any { it.id == _editedImage.value } }) _editedImage.value = null
    }

    private fun refreshSelection() {
        val strokeIds = _selected.value.mapTo(HashSet()) { it.id }
        val objects = _selectedObjects.value
        if (strokeIds.isEmpty() && objects.isEmpty()) return
        val pages = document.value?.handwriting?.pages.orEmpty()
        fun NotePage.objectIds(): Set<String> = HashSet<String>().apply {
            images.mapTo(this) { it.id }
            texts.mapTo(this) { it.id }
            shapes.mapTo(this) { it.id }
        }
        // Zaznaczenie mogło przy cofaniu wrócić na inną stronę niż ta zapamiętana.
        val page = pages.indexOfFirst { sheet ->
            sheet.strokes.any { it.id in strokeIds } || sheet.objectIds().any { it in objects }
        }
        val sheet = pages.getOrNull(page)
        if (sheet == null) {
            deselectLasso()
            return
        }
        val onPage = sheet.objectIds()
        _selected.value = sheet.strokes.filter { it.id in strokeIds }
        _selectedObjects.value = objects.filterTo(HashSet()) { it in onPage }
        _selectionPage.value = page
    }

    // Kształty

    private val _shapes = MutableStateFlow(shapesFrom(rememberedShapes, inkColor))
    val shapeSettings: StateFlow<ShapeSettings> = _shapes.asStateFlow()

    /** Blokada proporcji 1:1 z panelu - dla tych, którzy nie mają klawiatury. */
    private val _squareShapes = MutableStateFlow(rememberedShapes.square ?: false)
    val squareShapes: StateFlow<Boolean> = _squareShapes.asStateFlow()

    private val _selectedShape = MutableStateFlow<String?>(null)
    val selectedShape: StateFlow<String?> = _selectedShape.asStateFlow()

    fun addShape(page: Int, shape: ShapeElement) {
        val sheet = document.value?.page(page) ?: return
        val placed = shape.copy(id = UUID.randomUUID().toString())
        perform(ShapeChange(page, sheet.shapes, sheet.shapes + placed))
        _selectedShape.value = placed.id
        growIfNeeded(page)
    }

    fun selectShape(id: String?) {
        _selectedShape.value = id
    }

    /** Kształt wzięty do poprawek razem z numerem strony, na której leży. */
    fun currentShape(): Pair<Int, ShapeElement>? {
        val id = _selectedShape.value ?: return null
        val handwriting = document.value?.handwriting ?: return null
        handwriting.pages.forEachIndexed { index, sheet ->
            sheet.shapes.firstOrNull { it.id == id }?.let { return index to it }
        }
        return null
    }

    fun updateShape(page: Int, shape: ShapeElement, toHistory: Boolean) {
        val sheet = document.value?.page(page) ?: return
        val shapes = sheet.shapes.map { if (it.id == shape.id) shape else it }
        if (toHistory) {
            perform(ShapeChange(page, sheet.shapes, shapes))
        } else {
            editWithoutHistory { document -> document.withPage(page) { it.copy(shapes = shapes) } }
        }
    }

    /** Jak [commitTextBox]: domyka przeciąganie, obrót albo rozciąganie kształtu. */
    fun commitShape(page: Int, before: ShapeElement, after: ShapeElement) {
        val sheet = document.value?.page(page) ?: return
        val then = sheet.shapes.map { if (it.id == before.id) before else it }
        val now = sheet.shapes.map { if (it.id == after.id) after else it }
        perform(ShapeChange(page, then, now))
    }

    fun removeShape(page: Int, id: String) {
        val sheet = document.value?.page(page) ?: return
        if (sheet.shapes.none { it.id == id }) return
        perform(ShapeChange(page, sheet.shapes, sheet.shapes.filterNot { it.id == id }))
        if (_selectedShape.value == id) _selectedShape.value = null
    }

    fun removeSelectedShape() {
        val (page, shape) = currentShape() ?: return
        removeShape(page, shape.id)
    }

    fun setShapeKind(kind: ShapeKind) = updateShapeSettings { it.copy(kind = kind) }

    fun setShapeColor(argb: Int) = updateShapeSettings { it.copy(color = argb) }

    fun setShapeWidth(width: Float) = updateShapeSettings {
        it.copy(strokeWidth = width.coerceIn(Brushes.MIN_WIDTH, Brushes.MAX_WIDTH))
    }

    fun setShapeFill(argb: Int) = updateShapeSettings { it.copy(fill = argb) }

    fun setShapeOpacity(opacity: Float) = updateShapeSettings {
        it.copy(opacity = opacity.coerceIn(0.05f, 1f))
    }

    fun toggleSquareShapes() {
        val next = !_squareShapes.value
        _squareShapes.value = next
        saveShapeSettings(square = next)
    }

    /**
     * Ustawienia kształtu i, jeżeli jakiś jest wzięty, ten kształt razem z nimi.
     * Inaczej poprawienie koloru znaczyłoby skasować figurę i narysować ją od nowa.
     */
    private fun updateShapeSettings(transform: (ShapeSettings) -> ShapeSettings) {
        val next = transform(_shapes.value)
        _shapes.value = next
        currentShape()?.let { (page, shape) ->
            updateShape(page, shape.withSettings(next), toHistory = true)
        }
        saveShapeSettings()
    }

    private fun saveShapeSettings(square: Boolean = _squareShapes.value) {
        val current = _shapes.value
        viewModelScope.launch {
            runCatching {
                withContext(NonCancellable) {
                    settings.setShape(
                        RememberedShape(
                            kind = current.kind.name,
                            color = current.color,
                            strokeWidth = current.strokeWidth,
                            fill = current.fill,
                            opacity = current.opacity,
                            square = square,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Kształt przebrany w podane ustawienia. Zmiana rodzaju z linii na figurę
     * zamkniętą prostuje przy okazji boki: linia w lewo ma ujemną szerokość,
     * a prostokąt musi mieć dodatnią.
     */
    private fun ShapeElement.withSettings(settings: ShapeSettings): ShapeElement {
        val dressed = copy(
            color = settings.color,
            strokeWidth = settings.strokeWidth,
            fill = settings.fill,
            opacity = settings.opacity,
        )
        if (settings.kind == kind) return dressed
        if (settings.kind.open) return dressed.copy(kind = settings.kind)
        val box = box()
        return dressed.copy(
            kind = settings.kind,
            x = box.left,
            y = box.top,
            width = box.width,
            height = box.height,
        )
    }

    // Pola tekstowe

    /** Nowe pole; ([x], [y]) to jego środek - tam, gdzie się właśnie patrzy. */
    fun addTextBox(page: Int, x: Float, y: Float, argb: Int) {
        val sheet = document.value?.page(page) ?: return
        val (left, top) = TextBoxLayout.onSheet(x, y, TEXT_BOX_WIDTH, TEXT_BOX_HEIGHT, sheet.width, sheet.height)
        val box = TextBoxElement(
            id = UUID.randomUUID().toString(),
            x = left,
            y = top,
            width = TEXT_BOX_WIDTH,
            height = TEXT_BOX_HEIGHT,
            text = "",
            color = argb,
        )
        perform(FieldChange(page, sheet.texts, sheet.texts + box))
        _editedBox.value = box.id
    }

    fun updateTextBox(page: Int, box: TextBoxElement, toHistory: Boolean) {
        val sheet = document.value?.page(page) ?: return
        val boxes = sheet.texts.map { if (it.id == box.id) box else it }
        if (toHistory) {
            perform(FieldChange(page, sheet.texts, boxes))
        } else {
            editWithoutHistory { document -> document.withPage(page) { it.copy(texts = boxes) } }
        }
    }

    /**
     * Pisanie w polu. Do historii idzie tak jak w notatce tekstowej: ciąg
     * pisania bez przerwy to jeden krok. Dotąd nie było go tam wcale, więc
     * cofnięcie wstawienia pola i ponowienie oddawało pole puste.
     */
    fun typeInTextBox(page: Int, box: TextBoxElement) {
        val sheet = document.value?.page(page) ?: return
        val boxes = sheet.texts.map { if (it.id == box.id) box else it }
        if (boxes == sheet.texts) return
        perform(FieldChange(page, sheet.texts, boxes, typedIn = box.id), mergeable = true)
    }

    /**
     * Domyka przeciąganie albo rozciąganie pola: [before] to pole sprzed
     * gestu. Zwykłe [updateTextBox] z historią nie umie tego zapisać, bo w
     * trakcie gestu dokument ma już położenia pośrednie i „przed" wyszłoby
     * równe „po" - cofnięcie nie miałoby czego cofać.
     */
    fun commitTextBox(page: Int, before: TextBoxElement, after: TextBoxElement) {
        val sheet = document.value?.page(page) ?: return
        val then = sheet.texts.map { if (it.id == before.id) before else it }
        val now = sheet.texts.map { if (it.id == after.id) after else it }
        perform(FieldChange(page, then, now))
    }

    /**
     * Blok kodu na kartce to pole tekstowe w maszynowym kroju na ciemnej
     * płytce - od razu szersze, bo kod rzadko mieści się w wizytówce.
     * ([x], [y]) to środek, jak w [addTextBox].
     */
    fun addCodeBox(page: Int, x: Float, y: Float, argb: Int, background: Int) {
        val sheet = document.value?.page(page) ?: return
        val (left, top) = TextBoxLayout.onSheet(x, y, CODE_BOX_WIDTH, CODE_BOX_HEIGHT, sheet.width, sheet.height)
        val box = TextBoxElement(
            id = UUID.randomUUID().toString(),
            x = left,
            y = top,
            width = CODE_BOX_WIDTH,
            height = CODE_BOX_HEIGHT,
            text = "",
            color = argb,
            font = NoteFont.MONO,
            background = background,
        )
        perform(FieldChange(page, sheet.texts, sheet.texts + box))
        _editedBox.value = box.id
    }

    // Zdjęcia na kartce

    private val _editedImage = MutableStateFlow<String?>(null)
    val editedImage: StateFlow<String?> = _editedImage.asStateFlow()

    /** Wczytane bitmapy załączników - kartka rysuje z nich, nie z dysku. */
    private val _imageBitmaps = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val imageBitmaps: StateFlow<Map<String, Bitmap>> = _imageBitmaps.asStateFlow()

    init {
        /*
          Wczytywanie zdjęć chodzi na wątku roboczym, nie na głównym.

          `viewModelScope` domyślnie wpuszcza na wątek główny, a ten kolektor
          rusza przy KAŻDEJ zmianie dokumentu, czyli przy każdym pociągnięciu
          rysika. Dekodowanie zdjęcia stało wtedy w poprzek rysowania i ekran
          zamierał na sekundy - w ciemnym motywie nie do odróżnienia od
          zawieszenia, bo tło jest niemal czarne.

          Bitmapy nie dostają `recycle()`: kartka rysuje z tej samej mapy i
          zwolniona w tej chwili bitmapa mogłaby jeszcze siedzieć w widoku.
          Zwolnienie odwołania wystarcza, a przed brakiem pamięci broni
          zmniejszanie w [Bitmaps.decode].
        */
        viewModelScope.launch(failureHandler("wczytywanie zdjęć kartki")) {
            document.collect { doc ->
                val wanted = doc?.handwriting?.pages.orEmpty()
                    .flatMap { it.images }
                    .map { it.asset }
                    .toSet()
                val loaded = _imageBitmaps.value
                if (wanted == loaded.keys) return@collect
                val next = loaded.filterKeys { it in wanted }.toMutableMap()
                for (name in wanted - loaded.keys) {
                    val bitmap = withContext(Dispatchers.IO) {
                        val data = runCatching { repo.readAttachment(path, name) }.getOrNull()
                        data?.let { Bitmaps.decode(it) }
                    } ?: continue
                    next[name] = bitmap
                }
                _imageBitmaps.value = next
            }
        }
    }

    // Wybór zdjęcia trwa dłuższą chwilę i dzieje się poza edytorem, więc
    // miejsce wstawienia zapamiętuje się przy naciśnięciu przycisku.
    private var photoTarget: Triple<Int, Float, Float>? = null

    fun rememberPhotoTarget(page: Int, x: Float, y: Float) {
        photoTarget = Triple(page, x, y)
    }

    fun insertPhoto(data: ByteArray, extension: String) {
        val (page, x, y) = photoTarget ?: Triple(0, 60f, 60f)
        photoTarget = null
        val sheet = document.value?.page(page) ?: return
        viewModelScope.launch {
            try {
                // Nazwa z zegara, bo przy kolizji magazyn dokleja " (2)" ze
                // spacją - a jedna nazwa ma wskazywać jeden plik.
                val name = repo.writeAttachment(
                    notePath = path,
                    name = "zdjecie-${System.currentTimeMillis()}.$extension",
                    data = data,
                    mime = if (extension == "png") "image/png" else "image/jpeg",
                )
                // Na dysk idzie pełna rozdzielczość, do pamięci zmniejszona.
                val bitmap = withContext(Dispatchers.IO) { Bitmaps.decode(data) }

                // Zdjęcie wchodzi na pół szerokości kartki, w swoich proporcjach.
                val width = (sheet.width * 0.5f).coerceAtLeast(120f)
                val height = if (bitmap != null && bitmap.width > 0) {
                    width * bitmap.height / bitmap.width
                } else {
                    width * 0.75f
                }
                // Punkt z przycisku to środek zdjęcia, nie jego róg.
                val (left, top) = TextBoxLayout.onSheet(x, y, width, height, sheet.width, sheet.height)
                val image = ImageElement(
                    id = UUID.randomUUID().toString(),
                    asset = name,
                    x = left,
                    y = top,
                    width = width,
                    height = height,
                )
                if (bitmap != null) {
                    _imageBitmaps.value = _imageBitmaps.value + (name to bitmap)
                }
                perform(ImageChange(page, sheet.images, sheet.images + image))
                _editedImage.value = image.id
            } catch (e: Exception) {
                setError(e.message ?: words.photoSaveFailed)
            }
        }
    }

    fun editImage(id: String?) {
        _editedImage.value = id
    }

    fun updateImage(page: Int, image: ImageElement, toHistory: Boolean) {
        val sheet = document.value?.page(page) ?: return
        val images = sheet.images.map { if (it.id == image.id) image else it }
        if (toHistory) {
            perform(ImageChange(page, sheet.images, images))
        } else {
            editWithoutHistory { document -> document.withPage(page) { it.copy(images = images) } }
        }
    }

    /** Jak [commitTextBox], tylko dla zdjęcia. */
    fun commitImage(page: Int, before: ImageElement, after: ImageElement) {
        val sheet = document.value?.page(page) ?: return
        val then = sheet.images.map { if (it.id == before.id) before else it }
        val now = sheet.images.map { if (it.id == after.id) after else it }
        perform(ImageChange(page, then, now))
    }

    fun removeImage(page: Int, id: String) {
        val sheet = document.value?.page(page) ?: return
        perform(ImageChange(page, sheet.images, sheet.images.filterNot { it.id == id }))
        if (_editedImage.value == id) _editedImage.value = null
    }

    fun removeTextBox(page: Int, id: String) {
        val sheet = document.value?.page(page) ?: return
        perform(FieldChange(page, sheet.texts, sheet.texts.filterNot { it.id == id }))
        if (_editedBox.value == id) _editedBox.value = null
    }

    fun editTextBox(id: String?) {
        _editedBox.value = id
    }

    fun currentTextBox(): Pair<Int, TextBoxElement>? {
        val id = _editedBox.value ?: return null
        val handwriting = document.value?.handwriting ?: return null
        handwriting.pages.forEachIndexed { index, sheet ->
            sheet.texts.firstOrNull { it.id == id }?.let { return index to it }
        }
        return null
    }

    fun styleCurrentTextBox(transform: (TextBoxElement) -> TextBoxElement) {
        val (page, box) = currentTextBox() ?: return
        updateTextBox(page, transform(box), toHistory = true)
    }

    companion object {
        const val GROW_THRESHOLD = 90f

        private const val TEXT_BOX_WIDTH = 220f
        private const val TEXT_BOX_HEIGHT = 44f
        private const val CODE_BOX_WIDTH = 340f
        private const val CODE_BOX_HEIGHT = 140f

        internal fun pensFrom(
            saved: RememberedPen,
            inkColor: Int,
            highlighterColor: Int,
        ): PenSettings {
            val base = PenSettings(penColor = inkColor, highlighterColor = highlighterColor)
            return base.copy(
                penKind = saved.tool
                    ?.let { name -> runCatching { InkTool.valueOf(name) }.getOrNull() }
                    ?: base.penKind,
                /*
                  Zapamiętany dawny „Biały" zlewał się z kartką; wraca kolor
                  domyślny. Tak samo zwykły atrament: zapamiętany na jasnej
                  kartce jest czarny i na ciemnej byłby niewidoczny, więc
                  zamiast go przywracać, zostaje atrament TEJ kartki (przyszedł
                  z ekranu notatki jako `inkColor`). Kolory dobrane świadomie
                  - czerwony, zielony - wracają.
                */
                penColor = restoredInk(saved.color, base.penColor),
                penWidth = saved.width ?: base.penWidth,
                penOpacity = saved.opacity ?: base.penOpacity,
                highlighterColor = saved.highlighterColor ?: base.highlighterColor,
                highlighterWidth = saved.highlighterWidth ?: base.highlighterWidth,
                highlighterOpacity = saved.highlighterOpacity ?: base.highlighterOpacity,
                eraserRadius = saved.eraserRadius ?: base.eraserRadius,
                eraserFollowsSpeed = saved.eraserFollowsSpeed ?: base.eraserFollowsSpeed,
            )
        }

        internal fun shapesFrom(saved: RememberedShape, inkColor: Int): ShapeSettings {
            val base = ShapeSettings(color = inkColor)
            return base.copy(
                kind = saved.kind
                    ?.let { name -> runCatching { ShapeKind.valueOf(name) }.getOrNull() }
                    ?: base.kind,
                color = restoredInk(saved.color, base.color),
                strokeWidth = saved.strokeWidth ?: base.strokeWidth,
                fill = saved.fill ?: base.fill,
                opacity = saved.opacity ?: base.opacity,
            )
        }

        /*
          `RememberedPen.tool` to rodzaj tuszu (pióro, cienkopis…), nie przycisk
          paska. Zakreślacz ma tę samą nazwę w obu enumeracjach, więc wraca
          jako narzędzie; gumka i lasso nie są tu zapisywane.
        */
        internal fun toolFrom(saved: RememberedPen): EditorTool {
            val name = saved.tool ?: return EditorTool.PEN
            runCatching { EditorTool.valueOf(name) }.getOrNull()?.let { return it }
            return if (runCatching { InkTool.valueOf(name) }.getOrNull() == InkTool.HIGHLIGHTER) {
                EditorTool.HIGHLIGHTER
            } else {
                EditorTool.PEN
            }
        }

        private fun restoredInk(saved: Int?, fallback: Int): Int =
            saved
                ?.takeUnless { it == InkPalette.LEGACY_WHITE_ARGB }
                ?.takeUnless { InkPalette.isDefaultInk(it) }
                ?: fallback
    }

    class Factory(
        private val repo: LibraryRepository,
        private val settings: SettingsStore,
        private val path: String,
        private val inkColor: Int,
        private val highlighterColor: Int,
        private val pens: RememberedPen,
        private val shapes: RememberedShape,
        private val fingerBehavior: FingerBehavior,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HandwritingViewModel(
                repo,
                settings,
                path,
                inkColor,
                highlighterColor,
                pens,
                shapes,
                fingerBehavior,
            ) as T
    }
}
