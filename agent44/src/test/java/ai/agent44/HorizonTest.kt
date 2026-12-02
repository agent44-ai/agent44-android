package ai.agent44

import ai.agent44.ui.HorizonEyeLayout
import ai.agent44.ui.HorizonPlanet
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonTest {
    @Test
    fun `the planet is mixed from the brand, lit at the rim and dark at the core`() {
        val brand = Color(0xFF2F6BFF)
        val planet = HorizonPlanet.from(brand)
        assertTrue(planet.rim.red + planet.rim.green + planet.rim.blue > brand.red + brand.green + brand.blue)
        assertTrue(planet.core.red + planet.core.green + planet.core.blue < 0.4f)
    }

    @Test
    fun `eye proportions match the web`() {
        val big = HorizonEyeLayout.of(40f)
        assertEquals(4f, big.width, 1e-4f)
        assertEquals(1.85f, big.height / big.width, 1e-4f)
        assertEquals(2.9f, big.offset * 2 / big.width, 1e-4f)
        assertEquals(40f * 0.47f, big.centreY, 1e-4f)
        val small = HorizonEyeLayout.of(20f)
        assertEquals(2.4f, small.width, 1e-4f)
        assertEquals(10f, small.centreY, 1e-4f)
    }
}
