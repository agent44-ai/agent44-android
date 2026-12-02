package ai.agent44.ui.help

import ai.agent44.model.AskSource

/** A piece of an Ask AI answer: plain text, **bold**, `code`, or a `[n]` citation. */
internal sealed class AnswerPiece {
    data class Plain(val text: String) : AnswerPiece()
    data class Bold(val text: String) : AnswerPiece()
    data class Code(val text: String) : AnswerPiece()
    data class Citation(val n: Int, val raw: String) : AnswerPiece()
}

private val answerPattern = Regex("""\[(\d{1,2})]|\*\*([^*\n]+)\*\*|`([^`\n]+)`""")

/**
 * The answer's Markdown subset, as the help center's answers write it: `[n]` citations,
 * **bold** and `inline code`. Anything else stays as written, except stray `**` (a bold
 * left open while the answer streams in), which is dropped.
 */
internal fun parseAnswer(text: String): List<AnswerPiece> {
    val pieces = mutableListOf<AnswerPiece>()
    fun plain(s: String) {
        val t = s.replace("**", "")
        if (t.isNotEmpty()) pieces.add(AnswerPiece.Plain(t))
    }
    var last = 0
    for (m in answerPattern.findAll(text)) {
        plain(text.substring(last, m.range.first))
        val (n, bold, code) = m.destructured
        when {
            n.isNotEmpty() -> pieces.add(AnswerPiece.Citation(n.toInt(), m.value))
            bold.isNotEmpty() -> pieces.add(AnswerPiece.Bold(bold))
            else -> pieces.add(AnswerPiece.Code(code))
        }
        last = m.range.last + 1
    }
    plain(text.substring(last))
    return pieces
}

/**
 * The sources to list under an answer: in citation order, each article once (the same
 * article cited for two of its sections is one row, under its first number).
 */
internal fun distinctSources(sources: List<AskSource>): List<AskSource> =
    sources.sortedBy { it.n }.distinctBy { it.articleId ?: it.href }
