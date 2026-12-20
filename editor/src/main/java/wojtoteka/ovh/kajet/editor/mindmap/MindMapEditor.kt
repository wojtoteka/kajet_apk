package wojtoteka.ovh.kajet.editor.mindmap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import wojtoteka.ovh.kajet.core.design.component.TitleKeyboardOptions
import wojtoteka.ovh.kajet.core.design.component.releaseFocusWithKeyboard
import wojtoteka.ovh.kajet.core.design.component.titleKeyboardActions
import wojtoteka.ovh.kajet.core.design.FolderColor
import wojtoteka.ovh.kajet.core.design.Kajet
import wojtoteka.ovh.kajet.core.design.component.SectionLabel
import wojtoteka.ovh.kajet.core.design.component.CalculatorAction
import wojtoteka.ovh.kajet.core.design.component.IconAction
import wojtoteka.ovh.kajet.core.design.component.HorizontalRule
import wojtoteka.ovh.kajet.core.design.component.ColourDot
import wojtoteka.ovh.kajet.core.design.component.ColourPickerDialog
import wojtoteka.ovh.kajet.core.design.component.IconToggle
import wojtoteka.ovh.kajet.core.design.component.SecondaryButton
import wojtoteka.ovh.kajet.core.design.component.SizeField
import wojtoteka.ovh.kajet.core.design.component.SegmentedChoice
import wojtoteka.ovh.kajet.core.design.component.marginRule
import wojtoteka.ovh.kajet.core.design.component.drawStrokes
import wojtoteka.ovh.kajet.core.design.icon.KajetIcons
import wojtoteka.ovh.kajet.core.design.fontFamilyFor
import wojtoteka.ovh.kajet.core.model.MindEdge
import wojtoteka.ovh.kajet.core.model.NoteFont
import wojtoteka.ovh.kajet.core.model.MindNode
import wojtoteka.ovh.kajet.core.model.NodeShape
import wojtoteka.ovh.kajet.core.model.NoteAlign
import wojtoteka.ovh.kajet.core.text.LocalStrings
import wojtoteka.ovh.kajet.core.text.disconnectFrom
import wojtoteka.ovh.kajet.core.text.mapTally
import wojtoteka.ovh.kajet.core.text.percentOf
import wojtoteka.ovh.kajet.core.text.thisNode
import wojtoteka.ovh.kajet.editor.SaveIndicator
import wojtoteka.ovh.kajet.editor.scaledFromContent
import wojtoteka.ovh.kajet.editor.text.DrawingDialog
import wojtoteka.ovh.kajet.editor.undoKeys
import wojtoteka.ovh.kajet.storage.RememberedView
import kotlin.math.roundToInt

@Composable
fun MindMapEditor(
    model: MindMapViewModel,
    onBack: () -> Unit,
    onExport: () -> Unit,
    /* Puste, gdy konto nie ma asystenta - wtedy nie ma po nim ani śladu. */
    onAi: (() -> Unit)? = null,
) {
    val words = LocalStrings.current
    val document by model.document.collectAsStateWithLifecycle()
    val selected by model.selected.collectAsStateWithLifecycle()
    val edited by model.edited.collectAsStateWithLifecycle()
    val connecting by model.connecting.collectAsStateWithLifecycle()
    val inkLabel by model.inkLabel.collectAsStateWithLifecycle()
    val saveState by model.saveState.collectAsStateWithLifecycle()
    val lastSave by model.lastSave.collectAsStateWithLifecycle()
    val inCloud by model.inCloud.collectAsStateWithLifecycle()
    val recentColors by model.recentColors.collectAsStateWithLifecycle()
    val dragged by model.draggedLine.collectAsStateWithLifecycle()
    val selectedEdge by model.selectedEdge.collectAsStateWithLifecycle()
    val canUndo by model.canUndo.collectAsStateWithLifecycle()
    val canRedo by model.canRedo.collectAsStateWithLifecycle()

    val colors = Kajet.colors
    val map = document?.mindMap

    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    // 100% to jednostka mapy wielkości dp, jak piksel na stronie (MindMapView).
    val natural = LocalDensity.current.density
    var zoom by remember { mutableFloatStateOf(natural) }

    // Rozmiar planszy w pikselach: potrzebny, żeby zmieścić całą mapę w oknie
    // i żeby przyciski przybliżenia trzymały środek ekranu w miejscu.
    var boardSize by remember { mutableStateOf(IntSize.Zero) }
    val narrow = LocalConfiguration.current.screenWidthDp < 600

    fun show(view: BoardView) {
        offsetX = view.x
        offsetY = view.y
        zoom = view.zoom
    }

    fun zoomTo(target: Float) {
        val centre = Offset(boardSize.width / 2f, boardSize.height / 2f)
        show(MindMapView.zoomed(BoardView(offsetX, offsetY, zoom), target, centre, natural))
    }

    /*
      Widok wraca tam, gdzie go na tym urządzeniu zostawiono. Mapa otwierana
      tu pierwszy raz (albo zrobiona na stronie) pokazuje się cała, ale nie
      bliżej niż na 100%. Raz na otwarcie i dopiero, gdy jest i treść, i
      rozmiar planszy - dalsze zmiany nie mają szarpać widokiem spod ręki.
    */
    var viewRestored by remember { mutableStateOf(false) }
    LaunchedEffect(map != null, boardSize != IntSize.Zero) {
        if (viewRestored || map == null || boardSize == IntSize.Zero) return@LaunchedEffect
        viewRestored = true
        val known = model.rememberedView()
        show(
            if (known != null) {
                val limits = MindMapView.MIN_ZOOM * natural..MindMapView.MAX_ZOOM * natural
                BoardView(known.x, known.y, known.zoom.coerceIn(limits))
            } else {
                MindMapView.fitted(
                    nodes = map.nodes,
                    board = Size(boardSize.width.toFloat(), boardSize.height.toFloat()),
                    panel = null,
                    natural = natural,
                    closest = 1f,
                )
            },
        )
    }

    fun zoomBy(factor: Float) = zoomTo(zoom * factor)

    val density = LocalDensity.current

    // Ile góry planszy zajmuje pasek z tytułem, razem z odstępami wokół niego.
    var titleSpace by remember { mutableIntStateOf(0) }

    /*
      Wysokość panelu węzła. Liczona TUTAJ, a nie w samym panelu, bo plansza
      musi wiedzieć, ile miejsca u dołu jest zajęte.

      Panel kończy się pod paskiem z tytułem. Otwarta klawiatura zabiera
      planszy ponad połowę wysokości, a panel o stałych 460 dp rósł wtedy
      w górę aż pod tytuł, który zasłaniał mu nagłówek ze strzałką.
    */
    val panelMargin = if (narrow) 0.dp else 16.dp
    val panelLimit = if (narrow) {
        (LocalConfiguration.current.screenHeightDp * 0.45f).dp
    } else {
        460.dp
    }
    val panelHeight = if (boardSize.height == 0) {
        panelLimit
    } else {
        val underTitle = with(density) { (boardSize.height - titleSpace).toDp() } - panelMargin
        panelLimit.coerceAtMost(underTitle).coerceAtLeast(COLLAPSED_PANEL)
    }

    /*
      Okienko węzła zwija się strzałką w nagłówku do samego paska.

      Strzałka otwierała dotąd tylko „więcej ustawień", a samo okienko
      zostawało: na telefonie zakrywało prawie połowę planszy i nie dało się
      go zabrać inaczej niż odznaczając węzeł. Zwinięte zostaje zwinięte
      także po wybraniu innego węzła - kto je schował, chce widzieć mapę.
    */
    var panelOpen by rememberSaveable { mutableStateOf(true) }
    // Na telefonie klawiatura z otwartym okienkiem zostawiały z mapy pasek na
    // jeden węzeł. Na czas pisania w węźle okienko samo się zwija.
    val panelUnfolded = panelOpen && !(narrow && edited != null)
    val panelSpace = if (panelUnfolded) panelHeight else COLLAPSED_PANEL

    /*
      Plansza za wąska na dwa napisy obok siebie: telefon, ale też mały tablet
      w pionie albo okno obok drugiej aplikacji. Liczy się sama plansza, a nie
      ekran - pasek narzędzi już jej swoje zabrał.
    */
    val tightBoard = with(density) { boardSize.width.toDp() } < 720.dp

    /*
      Prawdziwy pomiar hasła w węźle - tym samym pismem, którym węzeł je
      rysuje, przy 100%. Serwer rozmiar tylko szacuje; tutaj po odpowiedzi
      KajetAI każdy dodany albo poprawiony węzeł dostaje najmniejszy rozmiar,
      w którym całe hasło się mieści, bez ręcznego rozciągania.
    */
    val measurer = rememberTextMeasurer()
    val bodyStyle = Kajet.type.body
    val measureNode: (MindNode) -> Pair<Float, Float>? = measure@{ node ->
        if (node.text.isBlank()) return@measure null
        val style = nodeTextStyle(bodyStyle, node, density = density, color = colors.text)
        val natural = measurer.measure(node.text, style, softWrap = false).size.width.toFloat()
        MindMapSizes.measured(
            natural = natural,
            paragraphs = node.text.split("\n").size,
        ) { usable ->
            val laid = measurer.measure(
                text = node.text,
                style = style,
                constraints = Constraints(maxWidth = usable.toInt().coerceAtLeast(1)),
            )
            laid.lineCount to laid.size.height.toFloat()
        }
    }

    val fitAfterAi by model.fitAfterAi.collectAsStateWithLifecycle()
    LaunchedEffect(fitAfterAi, map != null) {
        val fit = fitAfterAi ?: return@LaunchedEffect
        val nodes = map?.nodes ?: return@LaunchedEffect
        val sizes = nodes
            .filter { it.id in fit.ids }
            .mapNotNull { node -> measureNode(node)?.let { node.id to it } }
            .toMap()
        model.fitMeasured(fit, sizes)
    }

    val board = Size(boardSize.width.toFloat(), boardSize.height.toFloat())

    /** Miejsce, które na planszy zajmuje okienko węzła - otwarte albo zwinięte. */
    val panelRect = with(density) {
        val margin = panelMargin.toPx()
        val width = if (narrow) board.width else PANEL_WIDTH.toPx()
        Rect(
            left = margin,
            top = board.height - margin - panelSpace.toPx(),
            right = margin + width,
            bottom = board.height - margin,
        )
    }

    // Zaznaczenie bez węzła zdarza się po cofnięciu albo gdy ktoś usunie go na
    // innym urządzeniu - okienka wtedy nie ma i niczego nie zasłania.
    val selectedNode = selected?.let { id -> map?.nodes?.firstOrNull { it.id == id } }

    /*
      Zaznaczony węzeł ma zostać widoczny.

      Okienko węzła zasłania kawałek planszy - na telefonie cały dół, na
      tablecie lewą stronę - a klawiatura zabiera jej drugie tyle. Często
      znikał pod nimi właśnie ten węzeł, którego dotknięto albo który przed
      chwilą powstał. Plansza zjeżdża wtedy tak, żeby wypadł na środku tego,
      co z niej zostało. Gdy widać go w całości, nic się nie dzieje:
      przesuwanie mapy przy każdym dotknięciu byłoby gorsze od zasłoniętego
      węzła.
    */
    val shownFor = remember { ShownFor() }
    LaunchedEffect(selected, boardSize, panelUnfolded, selectedNode?.text) {
        // Schowana klawiatura tylko dokłada miejsca - mapa, którą ktoś w tym
        // czasie odsunął, nie ma wracać sama do węzła.
        val onlyGrew = shownFor.id == selected && shownFor.panelOpen == panelUnfolded &&
            shownFor.text == selectedNode?.text &&
            shownFor.board.width == boardSize.width && shownFor.board.height <= boardSize.height
        val node = model.map.nodes.firstOrNull { it.id == selected }
        val from = BoardView(offsetX, offsetY, zoom)
        val target = if (onlyGrew || node == null) {
            null
        } else {
            val plus = with(density) { (HANDLE_GAP + HANDLE_MAX).toPx() }
            MindMapView.revealed(from, node, board, panelRect, beside = plus)
        }
        if (target != null) {
            var done = 0f
            animate(initialValue = 0f, targetValue = 1f) { part, _ ->
                offsetX += (target.x - from.x) * (part - done)
                offsetY += (target.y - from.y) * (part - done)
                done = part
            }
        }
        // Dopiero po dojechaniu: ruch przerwany zmianą rozmiaru planszy ma się
        // policzyć od nowa, a nie zostać w pół drogi.
        shownFor.id = selected
        shownFor.panelOpen = panelUnfolded
        shownFor.text = selectedNode?.text
        shownFor.board = boardSize
    }

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        fun keepView() {
            if (viewRestored) {
                model.rememberView(RememberedView(offsetX, offsetY, zoom, boardSize.width.toFloat()))
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                keepView()
                model.saveNow()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            // Także przy zwykłym wyjściu do biblioteki, nie tylko z aplikacji.
            keepView()
            owner.lifecycle.removeObserver(observer)
        }
    }

    /*
      Tematy główne: węzły, do których nie prowadzi żadna linia. Na planszy
      mają mocniejszą ramkę i wyraźniejsze tło, więc od razu widać środek
      mapy - tak samo jak na stronie.
    */
    val roots = remember(map) {
        map?.let { content ->
            val withParent = content.edges.mapTo(HashSet()) { it.toId }
            content.nodes.mapNotNullTo(HashSet()) { node -> node.id.takeIf { it !in withParent } }
        } ?: emptySet()
    }

    /*
      Klawiatura podpięta do tabletu: te same skróty co na stronie. Plansza
      bierze skupienie po wybraniu węzła albo linii i po skończeniu pisania,
      a klawisze łapie tylko wtedy, gdy skupienie ma ona sama - w polu tytułu
      czy treści węzła Backspace dalej kasuje litery, a nie węzeł.
    */
    val boardFocus = remember { FocusRequester() }
    var boardFocused by remember { mutableStateOf(false) }
    LaunchedEffect(selected, selectedEdge, edited) {
        if (edited == null && (selected != null || selectedEdge != null)) {
            runCatching { boardFocus.requestFocus() }
        }
    }
    val onBoardKey: (KeyEvent) -> Boolean = handler@{ event ->
        if (event.type != KeyEventType.KeyDown) return@handler false
        val ctrl = event.isCtrlPressed || event.isMetaPressed
        if (event.key == Key.Escape) {
            when {
                edited != null -> model.edit(null)
                dragged != null -> model.cancelConnecting()
                connecting -> model.toggleConnecting()
                selectedEdge != null -> model.selectEdge(null)
                selected != null -> model.select(null)
                else -> return@handler false
            }
            return@handler true
        }
        if (!boardFocused) return@handler false
        val node = selected
        when {
            ctrl && event.key == Key.Z -> if (event.isShiftPressed) model.redo() else model.undo()
            ctrl && event.key == Key.Y -> model.redo()
            ctrl && event.key == Key.S -> model.saveNow()
            ctrl -> return@handler false
            event.key == Key.Tab && node != null -> model.addChild(node)
            (event.key == Key.Enter || event.key == Key.NumPadEnter) && node != null -> model.edit(node)
            event.key == Key.Delete || event.key == Key.Backspace -> {
                val edge = selectedEdge
                when {
                    edge != null -> model.disconnect(edge)
                    node != null -> model.removeNode(node)
                    else -> return@handler false
                }
            }
            else -> return@handler false
        }
        true
    }

    val toolbarOnRight by model.toolbarOnRight.collectAsStateWithLifecycle()
    val gridPaint = remember { GridPaint() }

    Row(Modifier.fillMaxSize().background(colors.desk)) {

        // Pasek narzędzi; leworęczni przestawiają go w ustawieniach na prawo.
        val rail: @Composable () -> Unit = {
        Column(
            Modifier
                // Węższy na telefonie, jak w bibliotece i edytorze tekstu:
                // 56 dp to tam ponad 15% szerokości ekranu.
                .width(if (narrow) 48.dp else Kajet.dimens.railWidth)
                .fillMaxHeight()
                .background(colors.desk)
                .marginRule(colors.line, atEnd = !toolbarOnRight)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconAction(KajetIcons.BackArrow, words.backToLibrary, { model.saveNow(); onBack() })
            HorizontalRule(Modifier.padding(horizontal = 12.dp))

            IconAction(
                icon = KajetIcons.NodeDot,
                description = words.newNode,
                // Na środku tego, na co się patrzy. Stały odstęp od rogu
                // stawiał węzeł dokładnie pod okienkiem z jego ustawieniami.
                onClick = {
                    val place = MindMapView.newNodePlace(
                        view = BoardView(offsetX, offsetY, zoom),
                        nodes = map?.nodes.orEmpty(),
                        board = board,
                        panel = panelRect,
                    )
                    model.addNode(place.x, place.y)
                },
            )
            IconAction(
                icon = KajetIcons.Plus,
                description = words.addBranch,
                onClick = { selected?.let { model.addChild(it) } },
                enabled = selected != null,
            )
            IconAction(
                icon = KajetIcons.AddPage,
                description = words.addSibling,
                onClick = { selected?.let { model.addSibling(it) } },
                enabled = selected != null,
            )
            IconAction(
                icon = KajetIcons.ShareArrow,
                description = if (connecting) {
                    words.finishConnecting
                } else {
                    words.connectToOthers
                },
                onClick = model::toggleConnecting,
                selected = connecting,
                enabled = selected != null || connecting,
            )
            IconAction(
                icon = KajetIcons.Pen,
                description = words.inkLabel,
                onClick = { selected?.let { model.openInkLabel(it) } },
                enabled = selected != null,
            )

            HorizontalRule(Modifier.padding(horizontal = 12.dp))

            IconAction(KajetIcons.MindMapIcon, words.arrangeBranches, { model.arrangeBranches(measureNode) })
            IconAction(
                icon = KajetIcons.FitToView,
                description = words.fitWholeMap,
                onClick = {
                    show(
                        MindMapView.fitted(
                            nodes = map?.nodes.orEmpty(),
                            board = board,
                            panel = panelRect.takeIf { selectedNode != null },
                            natural = natural,
                        ),
                    )
                },
            )

            HorizontalRule(Modifier.padding(horizontal = 12.dp))

            IconAction(KajetIcons.Undo, words.undo, model::undo, enabled = canUndo)
            IconAction(KajetIcons.Redo, words.redo, model::redo, enabled = canRedo)

            HorizontalRule(Modifier.padding(horizontal = 12.dp))

            IconAction(
                icon = KajetIcons.Favourites,
                description = if (document?.favorite == true) words.removeFromFavorites else words.addToFavorites,
                onClick = model::toggleFavorite,
                selected = document?.favorite == true,
            )
            IconAction(KajetIcons.Export, words.exportMap, onExport)
            if (onAi != null) IconAction(KajetIcons.Bulb, words.aiOpen, onAi)
            CalculatorAction()
            Spacer(Modifier.height(12.dp))
        }
        }

        if (!toolbarOnRight) rail()

        /*
          Przycięcie do granic planszy.

          Compose nie ucina niczego z siebie, a węzły stoją na przesunięciach
          liczonych od położenia mapy - po przesunięciu w prawo wychodzą one na
          minus i węzeł maluje się na pasku narzędzi. Plansza jest w rzędzie ZA
          paskiem, więc rysuje się na wierzchu i przykrywała mu ikony.

          Ta sama pułapka co przy podglądzie strony w edytorze kodu
          (CodeEditor.kt) i przy rysowaniu kresek (StrokeCanvas.onDraw).
        */
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clipToBounds()
                .onSizeChanged { next ->
                    // Środek widoku zostaje środkiem, gdy wyjeżdża klawiatura
                    // albo tablet się obraca. Mapa trzymała się górnego rogu,
                    // więc węzeł postawiony na środku lądował przy klawiaturze.
                    if (boardSize != IntSize.Zero) {
                        offsetX += (boardSize.width - next.width) / (2f * zoom)
                        offsetY += (boardSize.height - next.height) / (2f * zoom)
                    }
                    boardSize = next
                }
                .onKeyEvent(onBoardKey)
                .onFocusChanged { boardFocused = it.isFocused }
                .focusRequester(boardFocus)
                .focusable(),
        ) {
            if (map != null) {
                // Plansza. Dwa palce przesuwają i skalują - także na węźle -
                // a jeden palec w pustym miejscu przesuwa, stuknięty odznacza.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(colors.desk)
                        .pointerInput(Unit) {
                            detectPinch { centre, pan, scale ->
                                show(
                                    MindMapView.pinched(
                                        view = BoardView(offsetX, offsetY, zoom),
                                        centre = centre,
                                        pan = pan,
                                        scale = scale,
                                        natural = natural,
                                    ),
                                )
                            }
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, _, _ ->
                                offsetX -= pan.x / zoom
                                offsetY -= pan.y / zoom
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { touch ->
                                    // Dotknięcie linii łapie linię, dotknięcie pustego
                                    // miejsca odznacza wszystko.
                                    val edge = model.edgeAt(
                                        x = touch.x / zoom + offsetX,
                                        y = touch.y / zoom + offsetY,
                                        reach = EDGE_TOUCH_REACH.toPx() / zoom,
                                    )
                                    if (edge != null) model.selectEdge(edge) else model.select(null)
                                },
                                // Dwa dotknięcia pustego miejsca stawiają tam węzeł,
                                // punkt dotyku wypada mniej więcej w jego środku.
                                onDoubleTap = { touch ->
                                    model.addNode(
                                        x = touch.x / zoom + offsetX - 80f,
                                        y = touch.y / zoom + offsetY - 32f,
                                    )
                                },
                            )
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawDotGrid(offsetX, offsetY, zoom, colors.line, gridPaint)

                        // Linie między węzłami
                        val byId = map.nodes.associateBy { it.id }
                        for (edge in map.edges) {
                            val from = byId[edge.fromId] ?: continue
                            val to = byId[edge.toId] ?: continue
                            val picked = edge.id == selectedEdge
                            drawEdge(
                                from = from,
                                to = to,
                                offsetX = offsetX,
                                offsetY = offsetY,
                                zoom = zoom,
                                // Linia w barwie gałęzi, do której prowadzi - jak w edytorze WWW.
                                color = if (picked) {
                                    colors.accent
                                } else {
                                    nodeColor(to, colors.isDark).copy(alpha = 0.55f)
                                },
                                thick = picked,
                            )
                        }
                        // Linia ciągnięta palcem. Przerywana, bo jeszcze jej nie ma
                        // w mapie: dopiero powstanie, gdy palec puści.
                        dragged?.let { line ->
                            val from = map.nodes.firstOrNull { it.id == line.fromId }
                            if (from != null) {
                                drawLine(
                                    color = colors.accent,
                                    start = Offset(
                                        (from.x + from.width - offsetX) * zoom,
                                        (from.y + from.height / 2f - offsetY) * zoom,
                                    ),
                                    end = Offset(
                                        (line.x - offsetX) * zoom,
                                        (line.y - offsetY) * zoom,
                                    ),
                                    strokeWidth = 2.5f * zoom,
                                    cap = StrokeCap.Round,
                                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                                        floatArrayOf(12f * zoom, 9f * zoom),
                                    ),
                                )
                            }
                        }
                    }

                    map.nodes.forEach { node ->
                        NodeOnBoard(
                            node = node,
                            offsetX = offsetX,
                            offsetY = offsetY,
                            zoom = zoom,
                            selected = selected == node.id,
                            edited = edited == node.id,
                            root = node.id in roots,
                            connectTarget = dragged?.targetId == node.id,
                            // Wybrany węzeł po następnym stuknięciu otwiera się
                            // do pisania - bez celowania w szybkie dwa.
                            onSelect = {
                                if (selected == node.id && !connecting) {
                                    model.edit(node.id)
                                } else {
                                    model.select(node.id)
                                }
                            },
                            onAddBranch = { model.addChild(node.id) },
                            onEdit = { model.edit(node.id) },
                            onText = { model.setText(node.id, it) },
                            onUndo = model::undo,
                            onRedo = model::redo,
                            onDragStart = model::startDragging,
                            onDrag = { dx, dy -> model.moveNode(node.id, dx / zoom, dy / zoom) },
                            onDragEnd = model::finishDragging,
                            onResizeStart = model::startDragging,
                            // Rozmiar bierzemy z modelu, a nie ze zrzutu w tym lambda:
                            // w trakcie ciągnięcia węzeł rośnie z każdą klatką.
                            onResize = { dx, dy ->
                                model.map.nodes.firstOrNull { it.id == node.id }?.let { current ->
                                    model.resizeNode(
                                        id = node.id,
                                        width = current.width + dx / zoom,
                                        height = current.height + dy / zoom,
                                        finished = false,
                                    )
                                }
                            },
                            onResizeEnd = {
                                model.resizeNode(node.id, node.width, node.height, finished = true)
                            },
                            // Handle oddaje położenie palca w pikselach ekranu,
                            // a model liczy w układzie mapy, więc przeliczamy tu.
                            onConnectStart = {
                                model.startConnecting(
                                    fromId = node.id,
                                    x = node.x + node.width,
                                    y = node.y + node.height / 2f,
                                )
                            },
                            onConnectDrag = { screenX, screenY ->
                                model.dragConnection(
                                    x = screenX / zoom + offsetX,
                                    y = screenY / zoom + offsetY,
                                )
                            },
                            onConnectEnd = model::finishConnecting,
                            onConnectCancel = model::cancelConnecting,
                        )
                    }
                }

                if (connecting || dragged != null) {
                    Text(
                        text = if (dragged?.targetId != null) {
                            words.releaseToConnect
                        } else if (dragged != null) {
                            words.releaseOnEmpty
                        } else {
                            words.tapNodesToConnect
                        },
                        style = Kajet.type.label,
                        color = colors.onAccent,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            // Pod paskiem z tytułem, nie na nim.
                            .padding(top = with(density) { titleSpace.toDp() })
                            .background(colors.accent, RoundedCornerShape(Kajet.dimens.corner))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }

                // Dotknięta linia. Rozłączenie leży od razu pod ręką, bez chodzenia
                // po ustawieniach węzła.
                selectedEdge?.let { edgeId ->
                    val edge = map.edges.firstOrNull { it.id == edgeId }
                    if (edge != null) {
                        val byId = map.nodes.associateBy { it.id }
                        val names = listOfNotNull(byId[edge.fromId], byId[edge.toId])
                            .joinToString(" - ") { it.text.ifBlank { words.nodeWithoutName } }
                        Row(
                            Modifier
                                .align(Alignment.BottomCenter)
                                // Na wąskiej planszy nad przyciskami
                                // przybliżenia, bo obok nich się nie mieści.
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 16.dp,
                                    bottom = if (tightBoard) 64.dp else 16.dp,
                                )
                                .widthIn(max = 420.dp)
                                .background(colors.sheet, RoundedCornerShape(Kajet.dimens.corner))
                                .border(1.dp, colors.line, RoundedCornerShape(Kajet.dimens.corner))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Hasło miewa 500 znaków - bez skrócenia wypychało
                            // „Rozłącz" poza ekran.
                            Text(
                                text = names,
                                style = Kajet.type.label,
                                color = colors.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            BarTextAction(words.disconnect) { model.disconnect(edgeId) }
                            IconAction(KajetIcons.Close, words.keepConnection, { model.selectEdge(null) })
                        }
                    }
                }

                /*
                  Dyskretny rachunek mapy w rogu planszy.

                  Na wąskiej planszy go nie ma: pasek z tytułem sięga tam prawie
                  do końca, więc rachunek lądował na nim.
                */
                if (!tightBoard) {
                    Text(
                        text = words.mapTally(map.nodes.size, map.edges.size),
                        style = Kajet.type.meta,
                        color = colors.muted,
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                    )
                }

                // Przybliżenie przyciskami, z podglądem procentu. Środek ekranu
                // stoi w miejscu, więc mapa nie ucieka spod palca.
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        // Otwarty panel węzła zabiera dół planszy razem
                        // z przyciskami przybliżenia - wtedy wchodzą nad niego.
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = if (narrow && selectedNode != null) panelSpace + 12.dp else 12.dp,
                        )
                        .background(colors.sheet.copy(alpha = 0.94f), RoundedCornerShape(Kajet.dimens.corner))
                        .border(1.dp, colors.line, RoundedCornerShape(Kajet.dimens.corner))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconAction(
                        icon = KajetIcons.DividerLine,
                        description = words.zoomOut,
                        onClick = { zoomBy(0.9f) },
                        iconSize = 18.dp,
                        touchTarget = 40.dp,
                    )
                    // Stuknięcie w procent wraca do 100% - jak na stronie.
                    Text(
                        text = words.percentOf((zoom / natural * 100).roundToInt()),
                        style = Kajet.type.label,
                        color = colors.text,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .widthIn(min = 48.dp)
                            .focusProperties { canFocus = false }
                            .clickable(onClickLabel = words.actualSize, role = Role.Button) { zoomTo(natural) }
                            .padding(vertical = 10.dp),
                    )
                    IconAction(
                        icon = KajetIcons.Plus,
                        description = words.zoomIn,
                        onClick = { zoomBy(1.1f) },
                        iconSize = 18.dp,
                        touchTarget = 40.dp,
                    )
                }

                selected?.let { id ->
                    if (selectedNode != null) {
                        NodePanel(
                            node = selectedNode,
                            connections = model.nodeConnections(id),
                            recentColors = recentColors,
                            narrow = narrow,
                            panelHeight = panelHeight,
                            open = panelUnfolded,
                            onOpenChange = { open ->
                                panelOpen = open
                                // Kto w trakcie pisania sięga po ustawienia,
                                // ten skończył pisać.
                                if (open && narrow) model.edit(null)
                            },
                            // Na wąskim ekranie panel wisi na dole całą szerokością,
                            // żeby nie zasłaniał planszy stojąc na jej środku.
                            modifier = if (narrow) {
                                Modifier.align(Alignment.BottomCenter)
                            } else {
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = panelMargin, bottom = panelMargin)
                            },
                            onText = { model.setText(id, it) },
                            onUndo = model::undo,
                            onRedo = model::redo,
                            onShape = { model.setShape(id, it) },
                            onColor = { model.setColor(id, it) },
                            onCustomColor = { model.setCustomColor(id, it) },
                            onTextColor = { model.setTextColor(id, it) },
                            onRememberColor = { model.rememberColor(it) },
                            onFont = { model.setFont(id, it) },
                            onFontSize = { model.setFontSize(id, it) },
                            onBold = { model.setBold(id, it) },
                            onItalic = { model.setItalic(id, it) },
                            onAlign = { model.setAlign(id, it) },
                            onDisconnect = model::disconnect,
                            onInkLabel = { model.openInkLabel(id) },
                            onRemoveInk = { model.removeInkLabel(id) },
                            onDelete = { model.removeNode(id) },
                        )
                    }
                }

                if (map.nodes.isEmpty()) {
                    Column(
                        Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(words.emptyMap, style = Kajet.type.title, color = colors.text)
                        Text(
                            text = words.emptyMapAbout,
                            style = Kajet.type.body,
                            color = colors.muted,
                            modifier = Modifier.width(360.dp),
                        )
                    }
                }
            }

            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .onSizeChanged { titleSpace = it.height }
                    .padding(12.dp)
                    .background(colors.sheet.copy(alpha = 0.94f), RoundedCornerShape(Kajet.dimens.corner))
                    .border(1.dp, colors.line, RoundedCornerShape(Kajet.dimens.corner))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicTextField(
                    value = document?.title.orEmpty(),
                    onValueChange = model::setTitle,
                    singleLine = true,
                    textStyle = Kajet.type.titleSmall.copy(color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = TitleKeyboardOptions,
                    keyboardActions = titleKeyboardActions(),
                    /*
                      Waga bez wypełniania. Tytuł ma się mierzyć PO wskaźniku
                      zapisu, nie przed nim: bez tego zjadał całą szerokość
                      paska, a na wskaźnik zostawało zero i „Zapisane 12:01"
                      łamało się po jednej literze. Przy krótkim tytule pasek
                      dalej zwija się do jego długości.
                    */
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(min = 80.dp, max = if (narrow) 160.dp else 280.dp)
                        .releaseFocusWithKeyboard(),
                    decorationBox = { field ->
                        if (document?.title.isNullOrEmpty()) {
                            Text(words.unnamed, style = Kajet.type.titleSmall, color = colors.muted)
                        }
                        field()
                    },
                )
                SaveIndicator(state = saveState, lastSave = lastSave, inCloud = inCloud, live = model)
            }
        }

        if (toolbarOnRight) rail()
    }

    inkLabel?.let { id ->
        val node = map?.nodes?.firstOrNull { it.id == id }
        if (node != null) {
            DrawingDialog(
                onClose = model::closeInkLabel,
                onDone = { strokes, _, _ -> model.setInkLabel(id, strokes) },
                recentColors = recentColors,
                onRememberColor = model::rememberColor,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEdge(
    from: MindNode,
    to: MindNode,
    offsetX: Float,
    offsetY: Float,
    zoom: Float,
    color: Color,
    thick: Boolean = false,
) {
    val fromX = (from.x + from.width / 2f - offsetX) * zoom
    val fromY = (from.y + from.height / 2f - offsetY) * zoom
    val toX = (to.x + to.width / 2f - offsetX) * zoom
    val toY = (to.y + to.height / 2f - offsetY) * zoom

    val path = Path().apply {
        moveTo(fromX, fromY)
        val middleX = (fromX + toX) / 2f
        cubicTo(middleX, fromY, middleX, toY, toX, toY)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = (if (thick) 4f else 2f) * zoom, cap = StrokeCap.Round),
    )
}

/*
  Dwa palce na planszy: przesuwanie i skalowanie.

  Zdarzenia bierzemy w pierwszym przejściu (Initial), czyli PRZED węzłami.
  Przy dużym przybliżeniu palec prawie zawsze trafia w jakiś węzeł, a węzeł
  zabierał wtedy gest dla siebie: zamiast skalować mapę, jechał za palcem.
  Od drugiego palca gest należy do planszy, aż do puszczenia wszystkich.

  Rysik nie liczy się za palec - dłoń oparta o ekran przy przesuwaniu węzła
  rysikiem nie ma zamieniać się w szczypanie.
*/
private suspend fun PointerInputScope.detectPinch(
    onPinch: (centre: Offset, pan: Offset, scale: Float) -> Unit,
) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    var pinching = false
    do {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val pressed = event.changes.filter { it.pressed }
        if (pressed.size >= 2 && pressed.all { it.type == PointerType.Touch }) pinching = true
        if (pinching) {
            val centre = event.calculateCentroid(useCurrent = false)
            if (centre.isSpecified) onPinch(centre, event.calculatePan(), event.calculateZoom())
            event.changes.forEach { it.consume() }
        }
    } while (event.changes.any { it.pressed })
}

/** Jak daleko od linii jeszcze liczy się jako dotknięcie linii - opuszek palca. */
private val EDGE_TOUCH_REACH = 18.dp

/** Wysokość zwiniętego okienka węzła: nagłówek ze strzałką i wyściółka. */
private val COLLAPSED_PANEL = 70.dp

/** Odstęp plusa od krawędzi węzła - palec ma trafić w niego, nie w węzeł. */
private val HANDLE_GAP = 10.dp

/** Największy plus przy węźle; przy oddalaniu mapy maleje razem z nią. */
private val HANDLE_MAX = 32.dp

/** Szerokość okienka węzła, gdy stoi w rogu planszy. */
private val PANEL_WIDTH = 320.dp

/** Dla jakiego układu ekranu plansza ostatnio sprawdziła, czy węzeł widać. */
private class ShownFor {
    var id: String? = null
    var board: IntSize = IntSize.Zero
    var panelOpen: Boolean = true
    /** Hasło też, bo węzeł rośnie pod nim przy pisaniu i wychodził za ekran. */
    var text: String? = null
}

@Composable
private fun NodeOnBoard(
    node: MindNode,
    offsetX: Float,
    offsetY: Float,
    zoom: Float,
    selected: Boolean,
    edited: Boolean,
    /** Temat główny - bez linii prowadzącej do niego. */
    root: Boolean,
    connectTarget: Boolean,
    onSelect: () -> Unit,
    onAddBranch: () -> Unit,
    onEdit: () -> Unit,
    onText: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onResizeStart: () -> Unit,
    onResize: (Float, Float) -> Unit,
    onResizeEnd: () -> Unit,
    onConnectStart: () -> Unit,
    onConnectDrag: (Float, Float) -> Unit,
    onConnectEnd: () -> Unit,
    onConnectCancel: () -> Unit,
) {
    val words = LocalStrings.current
    val colors = Kajet.colors
    val density = LocalDensity.current
    val color = nodeColor(node, colors.isDark)

    val left = (node.x - offsetX) * zoom
    val top = (node.y - offsetY) * zoom
    val width = node.width * zoom
    val height = node.height * zoom
    val shape = if (node.shape == NodeShape.OVAL) {
        RoundedCornerShape(percent = 50)
    } else {
        RoundedCornerShape(Kajet.dimens.corner)
    }

    Box(
        Modifier
            // Wybrany na wierzchu: sąsiad nie może zasłonić mu plusa i rogu.
            .zIndex(if (selected) 1f else 0f)
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(
                width = with(density) { width.toDp() },
                height = with(density) { height.toDp() },
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(shape)
                // Tło lekko w barwie węzła (temat główny wyraźniej), jak na
                // stronie - gałęzie jednej barwy czyta się wtedy jako całość.
                .background(
                    color = color.copy(alpha = if (root) 0.15f else 0.07f).compositeOver(colors.sheet),
                    shape = shape,
                )
                .border(
                    // Węzeł pod ciągniętą linią dostaje grubszą obwódkę,
                    // żeby było widać, gdzie linia trafi po puszczeniu palca.
                    // Obwódka trzyma barwę węzła także przy zaznaczeniu -
                    // inaczej dobieranej barwy nie było widać na żywo.
                    width = when {
                        connectTarget -> 3.dp
                        root -> 2.5.dp
                        selected -> 2.dp
                        else -> 1.5.dp
                    },
                    color = if (connectTarget) colors.accent else color,
                    shape = shape,
                )
                /*
                  Podpis rysikiem - w węźle, NAD jego tłem.

                  Kreski rysowała plansza pod węzłami, a węzeł ma pełne tło,
                  więc podpis znikał pod nim: widać było tylko, że węzeł
                  urósł. Kreski są w jednostkach węzła (MindMapInk.fitted),
                  więc wystarczy je przeskalować - jak na stronie, w barwie
                  węzła i grubości 2.
                */
                .drawBehind {
                    if (node.ink.isNotEmpty()) {
                        drawStrokes(strokes = node.ink, color = color, scale = zoom, width = 2f * zoom)
                    }
                }
                .pointerInput(node.id) {
                    detectTapGestures(
                        onTap = { onSelect() },
                        onDoubleTap = { onEdit() },
                    )
                }
                .pointerInput(node.id) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = { onDragEnd() },
                        // Drugi palec zabiera gest planszy w połowie ruchu -
                        // przesunięty już węzeł i tak ma trafić do historii.
                        onDragCancel = { onDragEnd() },
                    ) { change, drag ->
                        change.consume()
                        onDrag(drag.x, drag.y)
                    }
                }
                /*
                  Hasło układamy raz, w rozmiarze 100%, a przybliżenie tylko
                  skaluje gotowy napis.

                  Wcześniej przy każdej klatce szczypania napis układał się od
                  nowa, pismem w innym rozmiarze. Szerokości liter zaokrąglały
                  się za każdym razem inaczej i wyraz z końca wiersza skakał
                  w dół i z powrotem, aż mapa migotała pod palcami. Teraz
                  wiersze łamią się tak samo przy każdym przybliżeniu.
                */
                .scaledFromContent(node.width, node.height, zoom)
                /*
                  Wyściółka w jednostkach mapy, nie w dp - na każdym ekranie.

                  Rozmiar węzła liczy MindMapSizes (i serwer, i strona),
                  zakładając PAD_X = 20 jednostek mapy - a jednostka mapy to
                  piksel urządzenia. Sztywne 10.dp na tablecie o gęstości 2,5
                  to 25 pikseli z każdej strony zamiast 10, czyli o 30 pikseli
                  mniej miejsca na hasło, niż przewidział rachunek. Wiersz,
                  który miał się zmieścić, schodził do następnego i znikał pod
                  krawędzią węzła - to dlatego bloczki od KajetAI trzeba było
                  na tablecie rozciągać ręcznie.
                */
                .padding(
                    horizontal = with(density) { (MindMapSizes.PAD_X / 2f).toDp() },
                    vertical = with(density) { (MindMapSizes.PAD_Y / 2f).toDp() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (edited) {
                /*
                  Pisanie od razu, bez trzeciego dotknięcia.

                  Pole hasła pojawiało się po dwóch dotknięciach (i przy nowej
                  gałęzi), ale bez kursora - klawiatura wychodziła dopiero po
                  kolejnym stuknięciu, a kursor stawał na początku hasła. Teraz
                  pole od razu bierze skupienie, z kursorem na końcu. Tekst
                  zawsze przychodzi z modelu (jak w BasicTextField na
                  napisach), więc zmiana z innego urządzenia też się pokaże.
                */
                val focus = remember { FocusRequester() }
                var field by remember(node.id) {
                    mutableStateOf(TextFieldValue(node.text, TextRange(node.text.length)))
                }
                // Pole jest skalowane razem z hasłem, więc kursor o stałej
                // grubości w dp przy 400% byłby gruby jak litera. Gęstość
                // podzielona przez przybliżenie trzyma go przy 2 dp na ekranie.
                val fieldDensity = Density(density.density / zoom, density.fontScale)
                CompositionLocalProvider(LocalDensity provides fieldDensity) {
                    BasicTextField(
                        value = field.copy(text = node.text),
                        onValueChange = { next ->
                            field = next
                            if (next.text != node.text) onText(next.text)
                        },
                        textStyle = nodeTextStyle(Kajet.type.body, node, fieldDensity, colors.text),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .undoKeys(onUndo, onRedo)
                            .focusRequester(focus),
                    )
                }
                LaunchedEffect(node.id) { runCatching { focus.requestFocus() } }
            } else {
                val style = nodeTextStyle(Kajet.type.body, node, density, colors.text)
                Text(
                    text = node.text.ifEmpty { if (node.ink.isEmpty()) words.tapTwiceToType else "" },
                    style = if (node.text.isEmpty()) style.copy(color = colors.muted) else style,
                    // Hasło dłuższe niż węzeł kończy się wielokropkiem, a nie
                    // urwaniem w pół litery - widać wtedy, że dalej coś jest.
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Zaznaczenie: akcentowy pierścień tuż pod obwódką barwy. Leży NAD
        // węzłem, a nie w nim - jako wcięcie zabierał hasłu po 3 dp z każdej
        // strony i zaznaczony węzeł potrafił uciąć ostatnie słowo.
        if (selected && !connectTarget) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(3.dp)
                    .border(width = 2.dp, color = colors.accent, shape = shape),
            )
        }

        /*
         * Plus przy węźle: stuknięty dodaje gałąź, pociągnięty prowadzi linię
         * do innego węzła (a puszczony w pustym miejscu stawia tam nowy).
         *
         * Stała tu mała kropka, która na stuknięcie nie robiła nic, a po
         * gałąź trzeba było jechać do paska na brzegu ekranu.
         *
         * Pojawia się dopiero przy zaznaczonym węźle, żeby plansza nie była
         * usiana kropkami. Leży przy prawej krawędzi, poza obrysem węzła,
         * więc nie zabiera miejsca tekstowi i nie myli się z przesuwaniem.
         */
        if (selected) {
            val side = with(density) { (26f * zoom).toDp().coerceIn(22.dp, HANDLE_MAX) }
            val handleGap = with(density) { HANDLE_GAP.toPx() }
            /*
              Położenie palca liczymy względem lewego górnego rogu planszy, bo
              model przelicza je potem na układ mapy. Zawsze ze świeżych miar:
              gest żyje dłużej niż jedno złożenie ekranu i po przesunięciu
              węzła albo planszy linia ruszałaby ze starego miejsca.
            */
            val startAt by rememberUpdatedState(onConnectStart)
            val dragTo by rememberUpdatedState { finger: Offset ->
                onConnectDrag(
                    left + width + handleGap + finger.x,
                    top + height / 2f - with(density) { side.toPx() } / 2f + finger.y,
                )
            }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    // Tuż za krawędzią węzła. Stał o pół jego szerokości dalej,
                    // a linia kończyła się o tyle samo obok palca - im większy
                    // węzeł, tym trudniej było nią w coś trafić.
                    .offset { IntOffset((side.toPx() + handleGap).roundToInt(), 0) }
                    .size(side)
                    .background(colors.accent, RoundedCornerShape(percent = 50))
                    .border(2.dp, colors.sheet, RoundedCornerShape(percent = 50))
                    .semantics {
                        contentDescription = words.branchOrConnect
                        role = Role.Button
                        onClick { onAddBranch(); true }
                    }
                    .pointerInput(node.id) { detectTapGestures(onTap = { onAddBranch() }) }
                    .pointerInput(node.id) {
                        detectDragGestures(
                            onDragStart = { startAt() },
                            onDragEnd = { onConnectEnd() },
                            onDragCancel = { onConnectCancel() },
                        ) { change, _ ->
                            change.consume()
                            dragTo(change.position)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = KajetIcons.Plus,
                    contentDescription = null,
                    tint = colors.onAccent,
                    modifier = Modifier.size(side * 0.7f),
                )
            }

            // Uchwyt zmiany rozmiaru w prawym dolnym rogu. Puszczenie palca
            // dopisuje zmianę do historii (resizeNode z finished = true).
            val grip = with(density) { (22f * zoom).toDp().coerceIn(16.dp, 24.dp) }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset {
                        val half = (grip.toPx() / 2f).roundToInt()
                        IntOffset(half, half)
                    }
                    .size(grip)
                    .background(colors.sheet, RoundedCornerShape(6.dp))
                    .border(2.dp, colors.accent, RoundedCornerShape(6.dp))
                    .semantics { contentDescription = words.dragToResize }
                    // Klucz z zoomem: po zmianie przybliżenia delta palca musi
                    // być dzielona świeżą wartością, nie tą sprzed gestu.
                    .pointerInput(node.id, zoom) {
                        detectDragGestures(
                            onDragStart = { onResizeStart() },
                            onDragEnd = { onResizeEnd() },
                            onDragCancel = { onResizeEnd() },
                        ) { change, drag ->
                            change.consume()
                            onResize(drag.x, drag.y)
                        }
                    },
            )
        }
    }
}

private fun nodeColor(node: MindNode, dark: Boolean): Color =
    if (node.customColor != 0) Color(node.customColor) else FolderColor.fromId(node.colorId).color(dark)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NodePanel(
    node: MindNode,
    connections: List<Pair<MindEdge, MindNode>>,
    recentColors: List<Int>,
    narrow: Boolean,
    /** Liczona przez planszę, bo ona odsuwa spod panelu zaznaczony węzeł. */
    panelHeight: Dp,
    /** Zwinięte okienko to sam nagłówek ze strzałką. */
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    modifier: Modifier,
    onText: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onShape: (NodeShape) -> Unit,
    onColor: (String) -> Unit,
    onCustomColor: (Int) -> Unit,
    onTextColor: (Int) -> Unit,
    /** Dokłada barwę do spisu „twoich kolorów" - po zamknięciu okna z tęczą. */
    onRememberColor: (Int) -> Unit,
    onFont: (NoteFont) -> Unit,
    onFontSize: (Float) -> Unit,
    onBold: (Boolean) -> Unit,
    onItalic: (Boolean) -> Unit,
    onAlign: (NoteAlign) -> Unit,
    onDisconnect: (String) -> Unit,
    onInkLabel: () -> Unit,
    onRemoveInk: () -> Unit,
    onDelete: () -> Unit,
) {
    val words = LocalStrings.current
    val colors = Kajet.colors
    var nodeColourPicker by remember { mutableStateOf(false) }
    var textColourPicker by remember { mutableStateOf(false) }

    // Na telefonie panel wisi na dole całą szerokością i nie przerasta
    // połowy ekranu, na tablecie stoi jak dotąd w rogu planszy.
    Column(
        modifier
            .then(if (narrow) Modifier.fillMaxWidth() else Modifier.width(PANEL_WIDTH))
            .heightIn(max = panelHeight)
            .background(colors.sheet, RoundedCornerShape(Kajet.dimens.corner))
            .border(1.dp, colors.line, RoundedCornerShape(Kajet.dimens.corner))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Cały nagłówek zwija i rozwija okienko, nie tylko mała strzałka.
        Row(
            Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = false }
                .clickable(
                    onClickLabel = if (open) words.collapsePanel else words.expandPanel,
                    role = Role.Button,
                ) { onOpenChange(!open) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(words.selectedNode, modifier = Modifier.weight(1f))
            // Strzałka w dół zwija okienko ku krawędzi, w górę je wyciąga.
            IconAction(
                icon = KajetIcons.ArrowDown,
                description = if (open) words.collapsePanel else words.expandPanel,
                onClick = { onOpenChange(!open) },
                modifier = Modifier.rotate(if (open) 0f else 180f),
                iconSize = 20.dp,
                touchTarget = 40.dp,
            )
        }

        if (open) {
            /*
              Podpis rysikiem na samej górze panelu, z napisem.

              Stał na dole, pod pismem, barwami i połączeniami - na telefonie
              trzeba było przewinąć panel, żeby go w ogóle zobaczyć, a na pasku
              była sama ikona pióra. Na stronie podpis leży w pasku nad węzłem,
              zawsze na wierzchu; tu tak samo. Obok zdjęcie podpisu, gdy jest -
              wcześniej nie dało się go usunąć inaczej niż razem z węzłem.
            */
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SecondaryButton(words.inkLabel, onInkLabel, icon = KajetIcons.Pen)
                if (node.ink.isNotEmpty()) {
                    SecondaryButton(words.removeInkLabel, onRemoveInk, icon = KajetIcons.Eraser)
                }
            }

            // Treść węzła da się poprawić tutaj, bez celowania w mały napis na planszy.
            SectionLabel(words.nodeText)
            BasicTextField(
                value = node.text,
                onValueChange = { onText(it.take(500)) },
                textStyle = Kajet.type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .undoKeys(onUndo, onRedo)
                    .heightIn(min = 40.dp, max = 120.dp)
                    .padding(vertical = 4.dp),
                decorationBox = { field ->
                    if (node.text.isEmpty()) {
                        Text(words.typeNodeText, style = Kajet.type.body, color = colors.muted)
                    }
                    field()
                },
            )
            HorizontalRule(color = colors.muted.copy(alpha = 0.5f))

            SectionLabel(words.textLabel)
            SegmentedChoice(
                options = NoteFont.entries,
                selected = node.font,
                name = { it.label(words) },
                onSelect = onFont,
            )

            /*
              Wielkość pisma: A−, liczba do wpisania, A+ - jak na stronie.
              Suwak trafiał w liczbę dopiero za którymś razem i każdy mijany
              rozmiar wpisywał do historii osobny krok cofania.
            */
            val pointSize = node.fontSize.roundToInt()
            val sizes = MindMapSizes.MIN_FONT_SIZE.roundToInt()..MindMapSizes.MAX_FONT_SIZE.roundToInt()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = words.fontSize,
                    style = Kajet.type.label,
                    color = colors.text,
                    modifier = Modifier.weight(1f),
                )
                IconAction(
                    icon = KajetIcons.Minus,
                    description = words.smallerText,
                    onClick = { onFontSize((pointSize - 1).coerceIn(sizes).toFloat()) },
                    enabled = pointSize > sizes.first,
                    iconSize = 18.dp,
                    touchTarget = 40.dp,
                )
                SizeField(
                    value = pointSize,
                    range = sizes,
                    onChange = { onFontSize(it.toFloat()) },
                    description = words.fontSize,
                )
                IconAction(
                    icon = KajetIcons.Plus,
                    description = words.largerText,
                    onClick = { onFontSize((pointSize + 1).coerceIn(sizes).toFloat()) },
                    enabled = pointSize < sizes.last,
                    iconSize = 18.dp,
                    touchTarget = 40.dp,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconToggle(
                    icon = KajetIcons.Bold,
                    description = words.bold,
                    checked = node.bold,
                    onCheckedChange = onBold,
                )
                IconToggle(
                    icon = KajetIcons.Italic,
                    description = words.italic,
                    checked = node.italic,
                    onCheckedChange = onItalic,
                )
                Box(Modifier.width(8.dp))
                NoteAlign.entries.forEach { align ->
                    IconAction(
                        icon = when (align) {
                            NoteAlign.LEFT -> KajetIcons.AlignLeft
                            NoteAlign.CENTER -> KajetIcons.AlignCentre
                            NoteAlign.RIGHT -> KajetIcons.AlignRight
                        },
                        description = align.label(words),
                        onClick = { onAlign(align) },
                        selected = node.align == align,
                        touchTarget = 40.dp,
                    )
                }
            }

            HorizontalRule()

            SectionLabel(words.nodeColour)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FolderColor.entries.forEach { variant ->
                    ColourDot(
                        color = variant.color(colors.isDark).toArgb(),
                        description = "${words.colourNamed} ${variant.label(words)}",
                        onClick = { onColor(variant.id) },
                        selected = node.customColor == 0 && node.colorId == variant.id,
                        diameter = 20.dp,
                    )
                }
                IconAction(KajetIcons.ColorSwatch, words.pickOwnColour, { nodeColourPicker = true })
            }

            SectionLabel(words.nodeTextColour)
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColourDot(
                    color = if (node.textColor != 0) node.textColor else colors.text.toArgb(),
                    description = words.nodeTextColour,
                    onClick = { textColourPicker = true },
                )
                Text(
                    text = if (node.textColor == 0) words.colourFromTheme else words.colourOwn,
                    style = Kajet.type.meta,
                    color = colors.muted,
                    modifier = Modifier.weight(1f),
                )
                // Raz nadanej barwy nie dało się zdjąć - zero to „z motywu".
                if (node.textColor != 0) {
                    BarTextAction(words.useThemeColour) { onTextColor(0) }
                }
            }

            SectionLabel(words.shapeLabel)
            SegmentedChoice(
                options = NodeShape.entries,
                selected = node.shape,
                name = { it.label(words) },
                onSelect = onShape,
            )

            // Połączenia od razu pod ręką. Rozłączanie to zwykła czynność,
            // a nie ustawienie, którego szuka się raz na rok.
            if (connections.isNotEmpty()) {
                HorizontalRule()
                SectionLabel(words.connections)
                Text(
                    text = words.connectionsAbout,
                    style = Kajet.type.meta,
                    color = colors.muted,
                )
                connections.forEach { (edge, neighbour) ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = neighbour.text.ifBlank { words.nodeWithoutName },
                            style = Kajet.type.body,
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconAction(
                            icon = KajetIcons.Close,
                            description = words.disconnectFrom(neighbour.text.ifBlank { words.thisNode() }),
                            onClick = { onDisconnect(edge.id) },
                            iconSize = 14.dp,
                            touchTarget = 36.dp,
                        )
                    }
                }
            }

            HorizontalRule()

            SecondaryButton(words.delete, onDelete, icon = KajetIcons.Bin, color = colors.danger)
        }
    }

    if (nodeColourPicker) {
        ColourPickerDialog(
            title = words.nodeColourTitle,
            color = if (node.customColor != 0) {
                node.customColor
            } else {
                FolderColor.fromId(node.colorId).color(colors.isDark).toArgb()
            },
            onChange = onCustomColor,
            onClose = { nodeColourPicker = false; onRememberColor(node.customColor) },
            withAlpha = false,
            recentColors = recentColors,
        )
    }

    if (textColourPicker) {
        ColourPickerDialog(
            title = words.nodeTextColourTitle,
            color = if (node.textColor != 0) node.textColor else colors.text.toArgb(),
            onChange = onTextColor,
            onClose = { textColourPicker = false; onRememberColor(node.textColor) },
            withAlpha = false,
            recentColors = recentColors,
        )
    }
}

/*
  Akcja paska, nie SecondaryButton. Ten ma 48 dp i obwódkę - w ciasnej
  karcie krawędzi odcinał się od tła i na telefonie łamał etykietę
  („Rozłącz"). Tu ten sam krój co nazwy węzłów, bez ramki.
*/
@Composable
private fun BarTextAction(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .height(48.dp)
            .focusProperties { canFocus = false }
            .clickable(
                onClick = onClick,
                onClickLabel = text,
                role = Role.Button,
            )
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Kajet.type.label,
            color = Kajet.colors.muted,
            maxLines = 1,
        )
    }
}

/**
 * Pismo hasła w węźle, w jednostkach mapy. Jedno miejsce i dla rysowania,
 * i dla pomiaru - inaczej zmierzony rozmiar nie zgadzałby się z tym, co widać.
 */
private fun nodeTextStyle(
    base: TextStyle,
    node: MindNode,
    density: Density,
    color: Color,
): TextStyle = base.copy(
    fontFamily = fontFamilyFor(node.font),
    fontSize = with(density) { node.fontSize.toSp() },
    // Szerokości liter bez zaokrąglania do pełnych pikseli. Pismo ma tu
    // kilkanaście pikseli, a ogląda się je nawet w 400% - zaokrąglone
    // odstępy byłoby wtedy widać jako krzywy skład.
    textMotion = TextMotion.Animated,
    /*
      Wysokość wiersza w em, nie w stałych sp z kroju body.

      `Kajet.type.body` ma lineHeight = 24.sp. copy() zostawia tę wartość,
      a pismo węzła ma swój rozmiar - wiersz musi iść za nim, inaczej hasło
      siada przy dolnej krawędzi i węzeł je ucina.
    */
    lineHeight = MindMapSizes.LINE_RATIO.em,
    fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal,
    fontStyle = if (node.italic) FontStyle.Italic else FontStyle.Normal,
    // Zero text colour means "pick one", so the theme colour keeps the
    // node readable in both light and dark.
    color = if (node.textColor != 0) Color(node.textColor) else color,
    textAlign = when (node.align) {
        NoteAlign.LEFT -> TextAlign.Start
        NoteAlign.CENTER -> TextAlign.Center
        NoteAlign.RIGHT -> TextAlign.End
    },
)

/** Pędzel kropek siatki - jeden na ekran, żeby nie powstawał co klatkę. */
private class GridPaint {
    val paint = android.graphics.Paint().apply {
        isAntiAlias = true
        strokeCap = android.graphics.Paint.Cap.ROUND
    }
    var points = FloatArray(0)
}

/*
  Siatka kropek jak na tablicy (i na stronie): jedzie i skaluje się razem
  z mapą, więc widać, że plansza się przesuwa, nawet gdy w kadrze nie ma
  węzła. Odstęp skacze o połowę albo dwa razy, żeby na ekranie zostawało
  między 16 a 40 pikseli - przy oddaleniu kropki nie zlewają się w plamę.
  Wszystkie kropki idą jednym wywołaniem drawPoints.
*/
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDotGrid(
    offsetX: Float,
    offsetY: Float,
    zoom: Float,
    color: Color,
    grid: GridPaint,
) {
    var step = 24f
    while (step * zoom < 16f) step *= 2f
    while (step * zoom > 40f) step /= 2f
    val gap = step * zoom
    // Kropka w środku kratki, jak wzór na stronie (cx = cy = step / 2).
    val firstX = (kotlin.math.floor(offsetX / step) * step + step / 2f - offsetX) * zoom
    val firstY = (kotlin.math.floor(offsetY / step) * step + step / 2f - offsetY) * zoom
    val columns = (size.width / gap).toInt() + 2
    val rows = (size.height / gap).toInt() + 2
    val needed = columns * rows * 2
    if (needed <= 0) return
    if (grid.points.size < needed) grid.points = FloatArray(needed)
    val points = grid.points
    var at = 0
    for (column in 0 until columns) {
        val x = firstX + column * gap
        for (row in 0 until rows) {
            points[at++] = x
            points[at++] = firstY + row * gap
        }
    }
    grid.paint.color = color.toArgb()
    grid.paint.strokeWidth = 2.2f
    drawContext.canvas.nativeCanvas.drawPoints(points, 0, at, grid.paint)
}
