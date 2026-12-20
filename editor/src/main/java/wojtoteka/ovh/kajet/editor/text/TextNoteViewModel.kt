package wojtoteka.ovh.kajet.editor.text

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException
import wojtoteka.ovh.kajet.core.ai.AiAssistant
import wojtoteka.ovh.kajet.core.ai.AiNoteKind
import wojtoteka.ovh.kajet.core.ai.AiOutcome
import wojtoteka.ovh.kajet.core.text.words
import wojtoteka.ovh.kajet.core.model.DrawingSource
import wojtoteka.ovh.kajet.core.model.ImageLines
import wojtoteka.ovh.kajet.core.model.InkStroke
import wojtoteka.ovh.kajet.core.model.InlineDrawing
import wojtoteka.ovh.kajet.core.model.NoteFont
import wojtoteka.ovh.kajet.core.model.NotePhoto
import wojtoteka.ovh.kajet.core.model.NoteDocument
import wojtoteka.ovh.kajet.core.model.TextAttachments
import wojtoteka.ovh.kajet.core.model.TextContent
import wojtoteka.ovh.kajet.core.model.NoteAlign
import wojtoteka.ovh.kajet.editor.NoteViewModel
import wojtoteka.ovh.kajet.editor.TextChange
import wojtoteka.ovh.kajet.ink.DrawingToImage
import wojtoteka.ovh.kajet.ink.PaperStrokes
import wojtoteka.ovh.kajet.storage.SettingsStore
import wojtoteka.ovh.kajet.storage.LibraryRepository

class TextNoteViewModel(
    private val repo: LibraryRepository,
    settings: SettingsStore,
    path: String,
) : NoteViewModel(repo, settings, path) {

    /**
     * Otwarte okno rysunku. [entry] puste znaczy nowy rysunek; wypełnione –
     * poprawianie rysunku, który już stoi w notatce, a [source] ma wtedy jego
     * kreski w barwach, w jakich je postawiono.
     */
    data class DrawingEdit(
        val entry: InlineDrawing? = null,
        val source: DrawingSource? = null,
    )

    private val _drawing = MutableStateFlow<DrawingEdit?>(null)
    val drawing: StateFlow<DrawingEdit?> = _drawing.asStateFlow()

    /*
      Poprawiony rysunek wraca do TEGO SAMEGO pliku, więc adres w treści notatki
      zostaje na miejscu, a przy odczycie ze schowka nic by się nie zmieniło:
      blok obrazka czyta plik raz, po adresie. Ten licznik rośnie po każdym
      zapisie poprawek i każe blokom wczytać rysunek jeszcze raz.
    */
    private val _drawingRevision = MutableStateFlow(0)
    val drawingRevision: StateFlow<Int> = _drawingRevision.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    /*
      Pliki z katalogu notatki i te z nich, na które treść wskazywała w trakcie
      tej wizyty. Zdjęcie albo rysunek usunięty z treści zostawiał dotąd swój
      plik - synchronizacja wysyłała go dalej i na stronie wisiał w
      załącznikach. Przy zamknięciu notatki plik, na który treść wskazywała,
      a już nie wskazuje, idzie do kasowania (patrz [tidyOnClose]).
    */
    private val knownFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val usedFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    init {
        viewModelScope.launch {
            runCatching { repo.attachmentNames(path) }.getOrNull()?.let { knownFiles += it }
            document.collect { current -> current?.text?.let(::noteUsedFiles) }
        }
    }

    private fun noteUsedFiles(text: TextContent) {
        for (name in knownFiles) {
            if (name !in usedFiles && TextAttachments.inUse(text, name)) usedFiles += name
        }
    }

    override fun tidyOnClose(document: NoteDocument): Tidy {
        val text = document.text ?: return Tidy(document)
        val removed = TextAttachments.removedDrawings(text)
        val unused = buildSet {
            for (drawing in removed) {
                add(drawing.asset)
                add(drawing.source)
            }
            for (name in usedFiles) if (!TextAttachments.inUse(text, name)) add(name)
        }.filterNot { TextAttachments.inUse(text, it) }
        val cleaned = if (removed.isEmpty()) {
            document
        } else {
            document.copy(text = TextAttachments.withoutRemovedDrawings(text))
        }
        return Tidy(cleaned, unused)
    }

    val markdown: String get() = document.value?.text?.markdown.orEmpty()

    val appearance: StateFlow<TextContent> = MutableStateFlow(TextContent()).also { state ->
        viewModelScope.launch {
            document.collect { current -> state.value = current?.text ?: TextContent() }
        }
    }.asStateFlow()

    private fun changeAppearance(transform: (TextContent) -> TextContent) {
        editWithoutHistory { document ->
            document.copy(text = transform(document.text ?: TextContent()))
        }
    }

    fun setFont(font: NoteFont) = changeAppearance { it.copy(font = font) }

    fun setFontSize(points: Float) = changeAppearance {
        it.copy(fontSize = TextContent.storedFontSize(points))
    }

    /**
     * Do spisu „twoich kolorów" barwa trafia dopiero po zamknięciu okna z
     * tęczą (rememberColor woła pasek formatowania). Tęcza zgłasza każdy
     * odcień mijany pod palcem, więc zapisywanie po drodze zapychało spis.
     */
    fun setTextColor(argb: Int) {
        changeAppearance { it.copy(textColor = argb) }
    }

    fun setAlign(align: NoteAlign) = changeAppearance { it.copy(align = align) }

    /**
     * Przejście ze starego ułożenia całej notatki na ułożenie akapitów:
     * [markdown] ma już znacznik przy każdym akapicie, a notatka jako całość
     * wraca do lewej. Jedna zmiana, więc zapis i synchronizacja widzą obie
     * rzeczy naraz.
     */
    fun alignEveryParagraph(markdown: String) {
        editWithoutHistory { document ->
            val text = document.text ?: TextContent()
            document.copy(text = text.copy(markdown = markdown, align = NoteAlign.LEFT))
        }
    }

    fun openDrawing() {
        _drawing.value = DrawingEdit()
    }

    fun closeDrawing() {
        _drawing.value = null
    }

    /**
     * Otwiera rysunek spod [asset] do poprawki. Bez zapisanych kresek nie ma
     * czego poprawiać – zostaje samo zdjęcie i o tym mówi komunikat.
     */
    fun editDrawing(asset: String) {
        viewModelScope.launch {
            val entry = document.value?.text?.drawings?.lastOrNull { it.asset == asset }
            val source = entry?.let { repo.store()?.readInlineDrawing(path, it.source) }
            if (entry == null || source == null) {
                setError(words.drawingWithoutStrokes)
                return@launch
            }
            _drawing.value = DrawingEdit(entry = entry, source = source)
        }
    }

    /**
     * Nowa treść notatki - krok, który da się cofnąć. [typing]: zmiana
     * z pisania; pisanie bez przerwy składa się w jeden krok cofania.
     */
    fun setContent(markdown: String, typing: Boolean = false) {
        val current = document.value ?: return
        val before = current.text?.markdown.orEmpty()
        if (before == markdown && current.text != null) return
        perform(TextChange(before, markdown), mergeable = typing)
    }

    /**
     * Naprawa zapisu przy otwarciu notatki (stare znaczniki). Treść wygląda
     * tak samo, więc to nie jest krok do cofania.
     */
    fun repairContent(markdown: String) {
        editWithoutHistory { document ->
            val text = document.text ?: TextContent()
            document.copy(text = text.copy(markdown = markdown))
        }
    }

    fun insert(fragment: String, start: Int, end: Int): Int {
        val content = markdown
        val from = start.coerceIn(0, content.length)
        val to = end.coerceIn(from, content.length)
        setContent(content.substring(0, from) + fragment + content.substring(to))
        return from + fragment.length
    }

    fun wrap(marker: String, start: Int, end: Int): IntRange {
        val content = markdown
        val from = start.coerceIn(0, content.length)
        val to = end.coerceIn(from, content.length)
        val middle = content.substring(from, to).ifEmpty { words.placeholderWord }
        val next = content.substring(0, from) + marker + middle + marker + content.substring(to)
        setContent(next)
        return (from + marker.length)..(from + marker.length + middle.length)
    }

    // Zdjęcia i rysunki

    /**
     * Miejsce dla wstawianego zdjęcia: [at] to znak treści, za którym ma
     * stanąć, [beside] mówi, czy ma stanąć OBOK poprzedniego zdjęcia,
     * w tym samym wierszu, a [width] to jego szerokość - zdjęcie wchodzące
     * obok bierze ją od sąsiada, żeby wiersz od razu był równy.
     */
    data class PhotoSpot(
        val at: Int,
        val beside: Boolean = false,
        val width: Float = ImageLines.FULL_WIDTH,
    )

    // Wybór zdjęcia w galerii albo aparacie trwa dłuższą chwilę i dzieje się
    // poza edytorem, więc miejsce wstawienia zapamiętuje się w chwili
    // naciśnięcia przycisku, a nie w chwili powrotu z wynikiem.
    private var photoSpot: PhotoSpot? = null

    fun rememberPhotoSpot(spot: PhotoSpot) {
        photoSpot = spot
    }

    fun takePhotoSpot(): PhotoSpot {
        val spot = photoSpot ?: PhotoSpot(markdown.length)
        photoSpot = null
        return spot.copy(at = spot.at.coerceIn(0, markdown.length))
    }

    /**
     * Zapis zdjęcia gotowy do wstawienia w treść.
     *
     * Zdjęcie stojące OBOK poprzedniego siedzi w tym samym wierszu, rozdzielone
     * samym odstępem - tak czyta wiersz ze zdjęciami [ImageLines] i tak samo
     * markdown na stronie. Zdjęcie od nowego wiersza dostaje własny wiersz.
     */
    private fun photoMarkdown(alt: String, name: String, spot: PhotoSpot): String {
        val photo = ImageLines.write(
            NotePhoto(alt = alt, url = "assets/$name", width = spot.width),
        )
        return if (spot.beside) " $photo" else "\n$photo\n"
    }

    fun insertPhoto(data: ByteArray, extension: String, spot: PhotoSpot) {
        viewModelScope.launch {
            _busy.value = words.savingPhoto
            try {
                // Nazwa z zegara, bo przy kolizji magazyn dokleja " (2)" ze spacją,
                // a takiego adresu nie czyta blok obrazka w podglądzie.
                val name = repo.writeAttachment(
                    notePath = path,
                    name = "zdjecie-${System.currentTimeMillis()}.$extension",
                    data = data,
                    mime = if (extension == "png") "image/png" else "image/jpeg",
                )
                knownFiles += name
                insert(photoMarkdown(words.photoAltText, name, spot), spot.at, spot.at)
            } catch (e: Exception) {
                setError(e.message ?: words.photoSaveFailed)
            } finally {
                _busy.value = null
            }
        }
    }

    fun insertDrawing(
        strokes: List<InkStroke>,
        width: Float,
        height: Float,
        spot: PhotoSpot,
    ) {
        if (strokes.isEmpty()) {
            _drawing.value = null
            return
        }
        viewModelScope.launch {
            _busy.value = words.savingDrawing
            try {
                // PNG siada na jasnym papierze markdowna, więc tło jest białe,
                // a tusz z ciemnej kartki idzie na grafit - inaczej kremowa
                // kreska znika. Źródło kresek zostaje w barwach edytora.
                val png = DrawingToImage.png(
                    strokes = PaperStrokes.of(strokes),
                    width = width,
                    height = height,
                    backgroundColor = PaperStrokes.PAGE,
                )
                val imageName =
                    repo.writeAttachment(path, "rysunek-${System.currentTimeMillis()}.png", png, "image/png")
                val sourceName = imageName.removeSuffix(".png") + ".strokes.json"
                knownFiles += imageName
                knownFiles += sourceName

                val store = repo.store()
                store?.writeInlineDrawing(
                    notePath = path,
                    name = sourceName,
                    drawing = DrawingSource(width = width, height = height, strokes = strokes),
                )

                editWithoutHistory { document ->
                    val text = document.text ?: TextContent()
                    document.copy(
                        text = text.copy(
                            drawings = text.drawings + InlineDrawing(
                                asset = imageName,
                                source = sourceName,
                                width = width,
                                height = height,
                            ),
                        ),
                    )
                }
                insert(photoMarkdown("rysunek", imageName, spot), spot.at, spot.at)
            } catch (e: Exception) {
                setError(e.message ?: words.drawingSaveFailed)
            } finally {
                _busy.value = null
                _drawing.value = null
            }
        }
    }

    /**
     * Poprawiony rysunek. Wraca pod tą samą nazwą pliku, którą ma w treści
     * notatki – dzięki temu poprawka nie zostawia po sobie ani drugiego
     * obrazka w notatce, ani porzuconego pliku w załącznikach.
     */
    fun saveDrawing(
        entry: InlineDrawing,
        strokes: List<InkStroke>,
        width: Float,
        height: Float,
    ) {
        if (strokes.isEmpty()) {
            _drawing.value = null
            return
        }
        viewModelScope.launch {
            _busy.value = words.savingDrawingChanges
            try {
                val png = DrawingToImage.png(
                    strokes = PaperStrokes.of(strokes),
                    width = width,
                    height = height,
                    backgroundColor = PaperStrokes.PAGE,
                )
                repo.putAttachment(path, entry.asset, png, "image/png")

                val store = repo.store()
                store?.writeInlineDrawing(
                    notePath = path,
                    name = entry.source,
                    drawing = DrawingSource(width = width, height = height, strokes = strokes),
                )

                editWithoutHistory { document ->
                    val text = document.text ?: TextContent()
                    document.copy(
                        text = text.copy(
                            drawings = text.drawings.map { drawing ->
                                if (drawing.asset == entry.asset) {
                                    drawing.copy(width = width, height = height)
                                } else {
                                    drawing
                                }
                            },
                        ),
                    )
                }
                _drawingRevision.value += 1
            } catch (e: Exception) {
                setError(e.message ?: words.drawingSaveFailed)
            } finally {
                _busy.value = null
                _drawing.value = null
            }
        }
    }

    suspend fun attachment(name: String): ByteArray? = repo.readAttachment(path, name)

    // --- Polecenie dla asystenta pisane w notatce (InlinePrompt) ---
    //
    // Bez panelu i bez żadnego znaku na ekranie: zmienia się sama notatka.
    // Model, a nie ekran, bo prośba trwa kilkadziesiąt sekund i ma przetrwać
    // obrót tabletu.

    /*
      Polecenia idą jedno po drugim. Każde zapamiętuje wersję sprzed siebie
      (prepareForAi) - dwa naraz nadpisałyby sobie nawzajem tę wersję.
    */
    private val inlineTurn = Mutex()

    /** Rośnie przy każdym zatrzymaniu; polecenie sprzed niego nie ma prawa nic zmienić. */
    private var inlineStops = 0
    private var inlinePending = 0

    /*
      Świeża zmiana asystenta. Przez [UNDO_WINDOW_MS] od chwili, gdy stanęła
      w notatce, Esc ją cofa - na wypadek, gdyby trzeba było natychmiast
      sprzątnąć wynik. Potem Esc wraca do zwykłej roli.
    */
    private var landed: InlineLanding.Landed? = null
    private var landedTimer: Job? = null

    private val _inlineBusy = MutableStateFlow(false)

    /**
     * Czy Esc ma co zrobić: polecenie w drodze albo świeża zmiana asystenta.
     * Po zatrzymaniu fałsz od razu, choć prośba może jeszcze wracać.
     */
    val inlineBusy: StateFlow<Boolean> = _inlineBusy.asStateFlow()

    private fun refreshInline() {
        _inlineBusy.value = inlinePending > 0 || landed != null
    }

    fun askInline(assistant: AiAssistant, instruction: String) {
        val noteId = document.value?.id ?: return
        val stops = inlineStops
        inlinePending++
        refreshInline()
        viewModelScope.launch {
            try {
                inlineTurn.withLock {
                    if (stops != inlineStops) return@withLock
                    prepareForAi()
                    val remoteBefore = remoteEditCount
                    val outcome = try {
                        assistant.ask(noteId, AiNoteKind.TEXT, instruction)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                    if (outcome is AiOutcome.Changed) {
                        settleInline(stopped = stops != inlineStops, merged = remoteEditCount != remoteBefore)
                    }
                }
            } finally {
                if (stops == inlineStops) {
                    inlinePending--
                    refreshInline()
                }
            }
        }
    }

    /**
     * Esc. Czekające polecenia przepadają, a zmiana z prośby, która już
     * poszła, zostanie cofnięta, gdy tylko wróci - serwer i tak ją zapisze,
     * więc samo przerwanie połączenia nic by nie dało. Świeża zmiana
     * (ostatnie [UNDO_WINDOW_MS]) znika od razu. Zwraca, czy było co robić.
     */
    fun stopInline(): Boolean {
        val undo = landed
        val working = inlinePending > 0
        if (!working && undo == null) return false
        if (working) {
            inlineStops++
            inlinePending = 0
        }
        if (undo != null) {
            landed = null
            landedTimer?.cancel()
            document.value?.text?.markdown?.let { current ->
                setInlineMarkdown(InlineLanding.revert(undo.shown, undo.withoutAi, current))
            }
        }
        refreshInline()
        return true
    }

    /*
      Zmiana asystenta wróciła. Przy poleceniu z panelu notatka po prostu
      wczytuje się od nowa; tutaj człowiek mógł w tym czasie pisać dalej,
      a edycja na żywo mogła już wstawić wynik na ekran - InlineLanding
      składa z tego to, co ma stanąć w notatce, i to samo bez asystenta.
    */
    private suspend fun settleInline(stopped: Boolean, merged: Boolean) {
        val before = versionBeforeAi?.text?.markdown
        val screen = document.value?.text?.markdown
        if (before == null || screen == null) {
            if (stopped) undoAi() else reloadAfterAi()
            return
        }
        if (!merged && screen == before) {
            if (stopped) {
                undoAi()
            } else {
                reloadAfterAi()
                document.value?.text?.markdown?.let { rememberLanded(InlineLanding.Landed(it, before)) }
            }
            return
        }
        val fromAi = runCatching { repo.readNote(path) }.getOrNull()?.text?.markdown
        if (fromAi == null) {
            if (stopped) undoAi() else reloadAfterAi()
            return
        }
        if (stopped) {
            setInlineMarkdown(InlineLanding.stop(before, screen, fromAi, merged))
        } else {
            val landing = InlineLanding.land(before, screen, fromAi, merged)
            setInlineMarkdown(landing.shown)
            rememberLanded(landing)
        }
    }

    // Zapis także wtedy, gdy na ekranie nic się nie zmienia: na dysku może
    // leżeć wersja ściągnięta z serwera, a ma leżeć ta z ekranu.
    //
    // Wynik asystenta i jego sprzątnięcie (Esc) to kroki historii jak każde
    // inne - „Cofnij" zdejmuje najpierw je, a dopiero potem własne pisanie.
    private fun setInlineMarkdown(markdown: String) {
        if (markdown != this.markdown) {
            setContent(markdown)
            return
        }
        editWithoutHistory { current ->
            current.copy(text = (current.text ?: TextContent()).copy(markdown = markdown))
        }
    }

    private fun rememberLanded(landing: InlineLanding.Landed) {
        landed = landing
        landedTimer?.cancel()
        landedTimer = viewModelScope.launch {
            delay(UNDO_WINDOW_MS)
            landed = null
            refreshInline()
        }
        refreshInline()
    }

    class Factory(
        private val repo: LibraryRepository,
        private val settings: SettingsStore,
        private val path: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TextNoteViewModel(repo, settings, path) as T
    }

    private companion object {
        /** Tyle po wstawieniu wyniku asystenta Esc jeszcze go cofa. */
        const val UNDO_WINDOW_MS = 5_000L
    }
}
