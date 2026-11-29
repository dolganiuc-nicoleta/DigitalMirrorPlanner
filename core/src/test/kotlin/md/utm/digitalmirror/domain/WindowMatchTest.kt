package md.utm.digitalmirror.domain

import md.utm.digitalmirror.domain.WindowMatch.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WindowMatchTest {

    @Test
    fun `nume prietenos si titlu curatat`() {
        assertEquals("Visual Studio", WindowMatch.appName("devenv"))
        assertEquals("Word", WindowMatch.appName("WINWORD"))
        assertEquals("Moodle UTM", WindowMatch.cleanTitle("Moodle UTM - Google Chrome"))
    }

    @Test
    fun `distragerile se recunosc dupa titlu`() {
        assertEquals(Kind.DISTRACTION, WindowMatch.kind("chrome", "Cum să… - YouTube - Google Chrome"))
        assertEquals(Kind.DISTRACTION, WindowMatch.kind("msedge", "Instagram"))
        assertEquals(Kind.WORK, WindowMatch.kind("chrome", "Moodle UTM - Google Chrome"))
        assertEquals(Kind.WORK, WindowMatch.kind("devenv", "MirrorApi - Microsoft Visual Studio"))
    }

    private val today = mapOf(1 to "Laborator PAD", 2 to "Licență: aplicația", 3 to "Sală")

    @Test
    fun `fereastra se potriveste cu activitatea de azi`() {
        assertEquals(1, WindowMatch.bestActivity("winword", "Laborator PAD 3 - Word", today))
        assertEquals(2, WindowMatch.bestActivity("winword", "Licenta_final.docx - Word", today))
    }

    @Test
    fun `fara cuvinte comune nu se potriveste`() {
        assertNull(WindowMatch.bestActivity("chrome", "Știri - Google Chrome", today))
        assertNull(WindowMatch.bestActivity("explorer", "Descărcări", today))
    }
}
