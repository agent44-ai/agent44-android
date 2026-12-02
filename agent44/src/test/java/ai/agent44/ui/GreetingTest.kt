package ai.agent44.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GreetingTest {
    @Test fun theGreetingLosesItsEmojiAndEndsWithAnExclamationMark() {
        assertEquals("Hi there!", plainGreeting("Hi there 👋", "Hi there!"))
        assertEquals("Hello!", plainGreeting("Hello 👋🏽!", "Hi there!"))
        assertEquals("Welcome to Akmi!", plainGreeting("Welcome to Akmi 🇬🇧", "Hi there!"))
        assertEquals("How are you?", plainGreeting("How are you?", "Hi there!"))
        assertEquals("Hi there!", plainGreeting("👋", "Hi there!"))
    }

    @Test fun theHandWavesAfterAGreetingThatHadOneOrTheDefault() {
        assertTrue(greetingWaves("Hi there 👋"))
        assertTrue(greetingWaves(""))
        assertFalse(greetingWaves("Welcome to Akmi"))
    }
}
