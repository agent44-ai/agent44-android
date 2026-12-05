package ai.agent44

import ai.agent44.ui.Agent44Motion
import ai.agent44.ui.EntranceTracker
import ai.agent44.ui.Motion
import ai.agent44.ui.horizonAnimates
import ai.agent44.ui.settleDamping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The motion contract (agent44-nextjs `docs/sdk/motion.md`): the same numbers in every SDK. */
class MotionTest {
    @Test
    fun `tokens match the contract`() {
        assertEquals(listOf(120, 200, 280, 340, 240), listOf(Motion.MICRO, Motion.SHORT, Motion.MEDIUM, Motion.LONG, Motion.EXIT))
        assertEquals(380f, Motion.SETTLE_STIFFNESS)
        assertEquals(0.8f, Motion.SETTLE_DAMPING)
        assertEquals(31.2f, settleDamping, 0.1f)
        assertEquals(30, Motion.CHIP_STAGGER)
        assertEquals(40, Motion.MESSAGE_STAGGER)
        assertEquals(3, Motion.MAX_STAGGER_STEPS)
        assertEquals(300L, Motion.SKELETON_DELAY)
        assertEquals(listOf(1200, 1800, 5500, 1200), listOf(Motion.TYPING_LOOP, Motion.SCAN_LOOP, Motion.BLINK_LOOP, Motion.SKELETON_PULSE))
        assertEquals(0.94f, Motion.PRESS)
        assertEquals(0.97f, Motion.CHIP_PRESS)
    }

    @Test
    fun `curves are easeOutCubic, easeInCubic and easeInOutCubic`() {
        assertEquals(0.875f, Motion.Enter.transform(0.5f), 0.01f)
        assertEquals(0.125f, Motion.Leave.transform(0.5f), 0.01f)
        assertEquals(0.5f, Motion.Move.transform(0.5f), 0.01f)
    }

    @Test
    fun `nothing animates on the first load, then only what arrives, staggered and capped`() {
        val tracker = EntranceTracker()
        assertTrue(tracker.update(listOf("a", "b")).isEmpty())
        val next = tracker.update(listOf("a", "b", "c", "d", "e", "f", "g"))
        assertEquals(mapOf("c" to 0, "d" to 40, "e" to 80, "f" to 120, "g" to 120), next)
    }

    @Test
    fun `an older page loaded above never animates`() {
        assertTrue(Motion.entrances(listOf("old1", "old2", "a", "b"), setOf("a", "b")).isEmpty())
    }

    @Test
    fun `typing dots fade 0_35 to 1 and lift, 200 ms apart`() {
        assertEquals(0.35f, Motion.typingDot(0, 0).first, 0.001f)
        assertEquals(1f, Motion.typingDot(600, 0).first, 0.001f)
        assertEquals(1f, Motion.typingDot(600, 0).second, 0.001f)
        assertEquals(1f, Motion.typingDot(800, 1).first, 0.001f)
    }

    @Test
    fun `a blink closes to 10 percent at 95 percent of the cycle`() {
        assertEquals(1f, Motion.blink(0.5f))
        assertEquals(0.1f, Motion.blink(0.95f), 0.001f)
        assertEquals(1f, Motion.blink(0.99f))
    }

    @Test
    fun `the horizon switch is the public motion switch`() {
        horizonAnimates = false
        assertEquals(false, Agent44Motion.animate)
        Agent44Motion.animate = true
        assertEquals(true, horizonAnimates)
    }
}
