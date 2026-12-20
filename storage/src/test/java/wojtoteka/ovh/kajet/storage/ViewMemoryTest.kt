package wojtoteka.ovh.kajet.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Miejsce w notatce pamiętane na urządzeniu, poza treścią notatki. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewMemoryTest {

    private val views = ViewMemory(RuntimeEnvironment.getApplication())

    @Test
    fun `widok wraca taki, jaki byl, osobno dla kazdej notatki`() {
        views.remember("a", RememberedView(-12.5f, 900f, 2.125f, 2800f))
        views.remember("b", RememberedView(1f, 2f, 1f, 1000f))

        assertThat(views.of("a")).isEqualTo(RememberedView(-12.5f, 900f, 2.125f, 2800f))
        assertThat(views.of("b")!!.y).isEqualTo(2f)
        assertThat(views.of("c")).isNull()
    }

    @Test
    fun `widoku bez rozmiaru nie ma co pamietac`() {
        views.remember("a", RememberedView(0f, 0f, 0f, 2800f))
        views.remember("b", RememberedView(0f, 0f, 1f, 0f))
        assertThat(views.of("a")).isNull()
        assertThat(views.of("b")).isNull()
    }

    @Test
    fun `najdawniejsze wypadaja`() {
        repeat(410) { views.remember("n$it", RememberedView(0f, it.toFloat(), 1f, 100f), now = it.toLong()) }
        assertThat(views.of("n0")).isNull()
        assertThat(views.of("n9")).isNull()
        assertThat(views.of("n10")).isNotNull()
        assertThat(views.of("n409")).isNotNull()
    }
}
