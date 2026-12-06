package ai.agent44.ui.help

import ai.agent44.R
import ai.agent44.model.AskDelta
import ai.agent44.model.AskDone
import ai.agent44.model.AskFailed
import ai.agent44.model.AskFailure
import ai.agent44.model.AskSource
import ai.agent44.model.AskSources
import ai.agent44.ui.CardRow
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.Gutter
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Route
import ai.agent44.ui.SdkCard
import ai.agent44.ui.SectionLabel
import ai.agent44.ui.StrongButton
import ai.agent44.ui.TitleBar
import ai.agent44.ui.UiScope
import ai.agent44.ui.messenger.keyboardCrowded
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class Phase { IDLE, ASKING, ANSWERED, NO_ANSWER, FAILED }

/** Ask AI: an answer written from the help center's articles, streamed, with its sources. */
@Composable
internal fun AskAiScreen(initialQuestion: String?) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val coroutines = rememberCoroutineScope()
    var question by rememberSaveable { mutableStateOf(initialQuestion.orEmpty()) }
    var asked by remember { mutableStateOf<String?>(null) }
    var answer by remember { mutableStateOf("") }
    var sources by remember { mutableStateOf<List<AskSource>>(emptyList()) }
    var phase by remember { mutableStateOf(Phase.IDLE) }
    var failure by remember { mutableStateOf<AskFailed?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    // The help center's intro to Ask AI, shown until the first question (as in the Flutter SDK).
    var intro by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { intro = runCatching { scope.client.help.info()?.aiIntro }.getOrNull().orEmpty() }

    fun ask(q: String) {
        val text = q.trim()
        if (text.isEmpty()) return
        job?.cancel()
        // The question moves up into the thread and the box is ready for the next one.
        question = ""
        asked = text
        answer = ""
        sources = emptyList()
        failure = null
        phase = Phase.ASKING
        job = coroutines.launch {
            scope.client.help.ask(text).collect { event ->
                when (event) {
                    is AskSources -> {
                        // A second, empty list after text: the model declined. Clear what was shown.
                        if (event.sources.isEmpty() && answer.isNotEmpty()) answer = ""
                        sources = event.sources
                    }
                    is AskDelta -> answer += event.text
                    is AskDone -> phase = if (event.answered && answer.isNotBlank()) Phase.ANSWERED else Phase.NO_ANSWER
                    is AskFailed -> {
                        failure = event
                        phase = Phase.FAILED
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (!initialQuestion.isNullOrBlank()) ask(initialQuestion) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        // Sideways with the keyboard up, the question box needs the room more than the title does.
        if (!keyboardCrowded()) ContentColumn { TitleBar(scope.strings.get(R.string.a44_ask_ai)) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
            ContentColumn {
                Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (phase == Phase.IDLE && asked == null) {
                        // Before the first question: what Ask AI is, like the Flutter SDK's.
                        Row(verticalAlignment = Alignment.Top) {
                            GlyphIcon(Glyphs.sparkle, 22.dp, palette.brandText)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                intro.ifBlank { scope.strings.get(R.string.a44_ask_ai_hint) },
                                color = palette.muted, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    // The question as the reader's bubble, at the end side.
                    asked?.let {
                        Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
                            Text(
                                it,
                                Modifier.clip(RoundedCornerShape(18.dp)).background(palette.brandTint).padding(horizontal = 14.dp, vertical = 10.dp),
                                color = palette.text, fontSize = 15.sp, lineHeight = 21.sp,
                            )
                        }
                    }
                    if (phase == Phase.ASKING && answer.isEmpty()) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.brand, trackColor = palette.chip)
                    }
                    if (answer.isNotEmpty()) AnswerText(answer, sources, scope)
                    // Each article once, even when the answer cites two of its sections.
                    val listed = distinctSources(sources)
                    if (phase == Phase.ANSWERED && listed.isNotEmpty()) {
                        SectionLabel(scope.strings.get(R.string.a44_sources))
                        SdkCard(rows = listed.map { s -> { CardRow("[${s.n}] ${s.title}", s.heading, icon = Glyphs.document) { openSource(scope, s) } } })
                    }
                    if (phase == Phase.NO_ANSWER || phase == Phase.FAILED) {
                        val text = if (phase == Phase.FAILED) failureText(scope, failure) else scope.strings.get(R.string.a44_ask_ai_no_answer)
                        Text(text, color = palette.muted, fontSize = 15.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (phase == Phase.FAILED && failure?.limited != true) {
                            TextButton(onClick = { asked?.let(::ask) }) { Text(scope.strings.get(R.string.a44_retry), color = palette.brandText) }
                        }
                        // The way out when nothing answers it: a full button, like the Help tab's.
                        StrongButton(scope.strings.get(R.string.a44_contact_team), icon = Glyphs.chat) {
                            coroutines.launch { scope.client.help.trackContactClick() }
                            scope.contactTeam()
                        }
                    }
                }
            }
        }
        ContentColumn {
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp).navigationBarsPadding(),
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text(scope.strings.get(R.string.a44_ask_ai_hint), color = palette.muted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { ask(question) }),
                trailingIcon = { IconButton(onClick = { ask(question) }) { GlyphIcon(Glyphs.send, 20.dp, palette.brandText, scope.strings.get(R.string.a44_send)) } },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border, focusedContainerColor = palette.card, unfocusedContainerColor = palette.card),
            )
        }
    }
}

private fun failureText(scope: UiScope, failure: AskFailed?): String = when (failure?.reason) {
    AskFailure.REJECTED -> failure.message
    AskFailure.NETWORK -> scope.strings.get(R.string.a44_offline)
    AskFailure.INTERRUPTED -> scope.strings.get(R.string.a44_ask_ai_interrupted)
    else -> scope.strings.get(R.string.a44_something_went_wrong)
}

private fun openSource(scope: UiScope, source: AskSource) {
    val id = source.articleId
    if (id != null) scope.push(Route.Article(id, source.title, source.href)) else scope.openLink(source.href)
}

@Composable
private fun AnswerText(answer: String, sources: List<AskSource>, scope: UiScope) {
    val palette = LocalPalette.current
    val style = TextLinkStyles(SpanStyle(color = palette.brandText, fontWeight = FontWeight.SemiBold))
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = palette.chip, fontSize = 14.sp)
    // The answer's Markdown subset (parseAnswer): [n] citations, **bold** and `code`.
    val text = buildAnnotatedString {
        for (piece in parseAnswer(answer)) {
            when (piece) {
                is AnswerPiece.Plain -> append(piece.text)
                is AnswerPiece.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(piece.text) }
                is AnswerPiece.Code -> withStyle(code) { append("\u00A0${piece.text}\u00A0") }
                is AnswerPiece.Citation -> {
                    val source = sources.firstOrNull { it.n == piece.n }
                    if (source != null) {
                        withLink(LinkAnnotation.Clickable("cite-${piece.n}", style) { openSource(scope, source) }) { append(piece.raw) }
                    } else {
                        append(piece.raw)
                    }
                }
            }
        }
    }
    Text(text, color = palette.text, fontSize = 16.sp, lineHeight = 24.sp)
    Spacer(Modifier.height(4.dp))
}
