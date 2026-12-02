package ai.agent44

import ai.agent44.ui.onColorFor
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeTest {
    @Test
    fun `text on a brand fill is white while it reaches 3 to 1`() {
        assertEquals(Color.White, onColorFor(Color(0xFF2F6BFF)))
        // Pure red: black scores higher by WCAG's ratio, but white is what reads.
        assertEquals(Color.White, onColorFor(Color(0xFFFF0000)))
        assertEquals(Color.Black, onColorFor(Color(0xFFFF8800)))
        assertEquals(Color.Black, onColorFor(Color(0xFFFFD400)))
    }
}
