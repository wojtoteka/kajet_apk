package wojtoteka.ovh.kajet.editor.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import wojtoteka.ovh.kajet.core.design.KajetTheme
import wojtoteka.ovh.kajet.core.model.NoteFont
import wojtoteka.ovh.kajet.core.model.TextContent
import wojtoteka.ovh.kajet.core.text.TabStops

/*
  Spacja wciskana raz za razem na końcu wiersza.

  Android zostawia spacje z końca wiersza „wiszące" za prawą krawędzią - nie
  zajmują miejsca i nie łamią wiersza. W notatce spacje piętrzyły się więc
  w jednym miejscu: kursor stał przy krawędzi, a do następnego wiersza nie
  przechodziło nic, dopóki nie wcisnęło się Entera.

  Tu łamanie wierszy liczy prawdziwy silnik tekstu Androida (natywna grafika
  Robolectrica), a nie jego zaślepka - inaczej nie byłoby czego sprawdzać.
*/
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpaceWrapUiTest {

    @get:Rule
    val rule = createComposeRule()

    /** Gdzie stoi kursor na końcu pola: wiersz i odległość od lewej krawędzi. */
    private data class Spot(val line: Int, val x: Float, val width: Int)

    private inner class Editor(markdown: String, private val appearance: TextContent) {
        var blocks by mutableStateOf(Blocks.split(markdown))
        var pending = PendingFormat()
        val markdown: String get() = Blocks.join(blocks)

        @Composable
        fun Content() {
            KajetTheme(darkTheme = false) {
                BlockEditor(
                    blocks = blocks,
                    attachment = { null },
                    attachmentRevision = 0,
                    isDrawing = { false },
                    onEditDrawing = {},
                    onBlocksChange = { blocks = it },
                    onTapBelow = {},
                    selectedPhoto = null,
                    onSelectPhoto = {},
                    keyToFocus = null,
                    onFocusTaken = {},
                    onBlockFocused = { _, _ -> },
                    onFocusBlock = {},
                    onSelection = {},
                    // Tak samo jak TextEditor: każde naciśnięcie idzie przez TextEdit.
                    onTyped = { previous, typed ->
                        if (previous.text == typed.text) {
                            null
                        } else {
                            val outcome = TextEdit.typed(previous, typed, pending)
                            pending = outcome.pending
                            outcome.field
                        }
                    },
                    appearance = appearance,
                )
            }
        }
    }

    private fun open(markdown: String, appearance: TextContent = TextContent()): Editor {
        val editor = Editor(markdown, appearance)
        rule.setContent { editor.Content() }
        rule.waitForIdle()
        return editor
    }

    private fun field(index: Int = 0): SemanticsNodeInteraction =
        rule.onAllNodes(hasSetTextAction())[index]

    private fun cursorAtEnd(index: Int) {
        field(index).performClick()
        val length = field(index).fetchSemanticsNode().config[SemanticsProperties.EditableText].text.length
        field(index).performSemanticsAction(SemanticsActions.SetSelection) { it(length, length, false) }
        rule.waitForIdle()
    }

    private fun type(text: String, index: Int = 0) {
        field(index).performTextInput(text)
        rule.waitForIdle()
    }

    private fun layout(index: Int = 0): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        field(index).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    /** Kursor na samym końcu pola - tam, gdzie się pisze. */
    private fun end(index: Int = 0): Spot {
        val layout = layout(index)
        val end = layout.layoutInput.text.length
        return Spot(layout.getLineForOffset(end), layout.getCursorRect(end).left, layout.size.width)
    }

    /**
     * Wciska spację [times] razy i za każdym razem patrzy, gdzie poszedł
     * kursor: o szerokość zwykłej spacji w prawo albo na początek następnego
     * wiersza, za jedną spację - i zawsze w granicach pola.
     */
    private fun spamSpace(times: Int, index: Int = 0): Spot {
        var before = end(index)
        // Szerokość spacji: o tyle idzie kursor po pierwszej, zwykłej spacji za słowem.
        var space = 0f
        repeat(times) { press ->
            type(" ", index)
            val now = end(index)
            val message = "spacja nr ${press + 1}: było $before, jest $now"
            assertWithMessage(message).that(now.x).isAtMost(now.width.toFloat())
            if (press == 0) space = now.x - before.x
            if (now.line == before.line) {
                assertWithMessage(message).that(now.x - before.x).isWithin(1f).of(space)
            } else {
                assertWithMessage(message).that(now.line).isEqualTo(before.line + 1)
                assertWithMessage(message).that(now.x).isWithin(1f).of(space)
            }
            before = now
        }
        assertThat(space).isGreaterThan(1f)

        // Wiersze z samymi spacjami są tak samo wysokie jak wiersz z tekstem.
        val layout = layout(index)
        val height = layout.getLineBottom(0) - layout.getLineTop(0)
        for (line in 1 until layout.lineCount) {
            assertWithMessage("wiersz $line")
                .that(layout.getLineBottom(line) - layout.getLineTop(line)).isWithin(0.5f).of(height)
        }
        return before
    }

    @Test
    fun `spacje wciskane na koncu wiersza przechodza do nastepnego`() {
        val editor = open("Ala")
        cursorAtEnd(0)

        val last = spamSpace(SPACES)

        assertThat(last.line).isAtLeast(1)
        // W treści dalej zwykłe spacje - zmienia się tylko to, co widać.
        assertThat(editor.markdown).isEqualTo("Ala" + " ".repeat(SPACES))
    }

    // Archivo i Plex Mono nie mają znaku łamania wiersza - Android bierze go
    // z czcionki systemowej, a spacje mają mimo to zostać w czcionce notatki.
    // Duża czcionka, żeby różnicy szerokości nie zjadło zaokrąglenie do piksela.

    @Test
    fun `w notatce pisanej Archivo spacje tez przechodza do nastepnego wiersza`() =
        spacesWrapIn(TextContent(font = NoteFont.HEADING, fontSize = 40f))

    @Test
    fun `w notatce pisanej Plex Mono spacje tez przechodza do nastepnego wiersza`() =
        spacesWrapIn(TextContent(font = NoteFont.MONO, fontSize = 40f))

    private fun spacesWrapIn(appearance: TextContent) {
        val editor = open("Ala", appearance)
        cursorAtEnd(0)

        val last = spamSpace(SPACES)

        assertThat(last.line).isAtLeast(1)
        assertThat(editor.markdown).isEqualTo("Ala" + " ".repeat(SPACES))
    }

    @Test
    fun `slowo za spacjami pisze sie za nimi`() {
        val editor = open("Ala")
        cursorAtEnd(0)
        spamSpace(SPACES)
        val spaces = end()
        type("kota")

        val now = end()
        assertThat(now.line).isEqualTo(spaces.line)
        assertThat(now.x).isGreaterThan(spaces.x)
        assertThat(editor.markdown).isEqualTo("Ala" + " ".repeat(SPACES) + "kota")
    }

    @Test
    fun `w bloku kodu spacje tez przechodza do nastepnego wiersza`() {
        val editor = open("Ala\n\n```\nkod\n```")
        cursorAtEnd(1)

        val last = spamSpace(SPACES, index = 1)

        assertThat(last.line).isAtLeast(1)
        assertThat(editor.markdown).isEqualTo("Ala\n\n```\nkod" + " ".repeat(SPACES) + "\n```")
    }

    /**
     * Sprawdzian samego testu: bez [TabStops] z `wrapSpaces` Android trzyma
     * spacje w jednym wierszu, za prawą krawędzią - dokładnie tak, jak
     * wyglądał błąd. Gdyby ten test przestał przechodzić, testy wyżej
     * niczego by nie dowodziły.
     */
    @Test
    fun `bez przenoszenia spacje wisza za prawa krawedzia`() {
        var value by mutableStateOf(TextFieldValue("Ala"))
        rule.setContent {
            KajetTheme(darkTheme = false) {
                Box(Modifier.width(200.dp)) {
                    BasicTextField(
                        value = value,
                        onValueChange = { value = it },
                        visualTransformation = TabStops(),
                    )
                }
            }
        }
        cursorAtEnd(0)
        repeat(SPACES) { type(" ") }

        val last = end()
        assertThat(last.line).isEqualTo(0)
        assertThat(last.x).isGreaterThan(last.width.toFloat())
    }

    private companion object {
        /** Tyle spacji z nawiązką wychodzi poza szerokość pola. */
        const val SPACES = 160
    }
}
