package ai.agent44.ui

import ai.agent44.model.AskSource
import ai.agent44.ui.help.AnswerPiece
import ai.agent44.ui.help.distinctSources
import ai.agent44.ui.help.parseAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UxRulesTest {
    @Test fun theBadgeCapsAt99() {
        assertEquals("1", unreadBadgeText(1))
        assertEquals("9", unreadBadgeText(9))
        assertEquals("10", unreadBadgeText(10))
        assertEquals("99", unreadBadgeText(99))
        assertEquals("99+", unreadBadgeText(100))
        assertEquals("99+", unreadBadgeText(1234))
    }

    @Test fun theCacheKeepsOneOwnersScreens() {
        ScreenCache.clear()
        ScreenCache.put("a", "home", "A's home")
        assertEquals("A's home", ScreenCache.get<String>("a", "home"))
        // Another user finds nothing, and storing as them forgets A's.
        assertNull(ScreenCache.get<String>("b", "home"))
        ScreenCache.put("b", "conversations", "B's list")
        assertNull(ScreenCache.get<String>("a", "home"))
        assertNull(ScreenCache.get<String>("b", "home"))
        assertEquals("B's list", ScreenCache.get<String>("b", "conversations"))
        ScreenCache.clear()
        assertNull(ScreenCache.get<String>("b", "conversations"))
    }

    @Test fun answersRenderBoldCodeAndCitations() {
        val pieces = parseAnswer("Open **Settings** and tap `Reset` [1]. Done [2]")
        assertEquals(
            listOf(
                AnswerPiece.Plain("Open "),
                AnswerPiece.Bold("Settings"),
                AnswerPiece.Plain(" and tap "),
                AnswerPiece.Code("Reset"),
                AnswerPiece.Plain(" "),
                AnswerPiece.Citation(1, "[1]"),
                AnswerPiece.Plain(". Done "),
                AnswerPiece.Citation(2, "[2]"),
            ),
            pieces,
        )
    }

    @Test fun anUnfinishedBoldOrBacktickStaysReadable() {
        // Mid-stream: the closing marks haven't arrived yet.
        assertEquals(listOf(AnswerPiece.Plain("Tap Sett")), parseAnswer("Tap **Sett"))
        assertEquals(listOf(AnswerPiece.Plain("Tap `Res")), parseAnswer("Tap `Res"))
    }

    @Test fun sourcesListEachArticleOnce() {
        val sources = listOf(
            AskSource(2, "Billing", "https://help/x/a2", "Refunds", "a2"),
            AskSource(1, "Billing", "https://help/x/a2", "Plans", "a2"),
            AskSource(3, "Account", "https://help/x/a3", null, "a3"),
            AskSource(4, "Elsewhere", "https://example.com/page"),
            AskSource(5, "Elsewhere", "https://example.com/page"),
        )
        assertEquals(listOf(1, 3, 4), distinctSources(sources).map { it.n })
    }
}
