package ai.agent44.ui.messenger

import ai.agent44.R
import ai.agent44.model.AnimationContent
import ai.agent44.model.AudioContent
import ai.agent44.model.CarouselContent
import ai.agent44.model.ConfirmContent
import ai.agent44.model.ConfirmStatus
import ai.agent44.model.Conversation
import ai.agent44.model.FieldContent
import ai.agent44.model.FileContent
import ai.agent44.model.MessageAuthor
import ai.agent44.model.MessengerSettings
import ai.agent44.model.PickerContent
import ai.agent44.model.TextContent
import ai.agent44.ui.Avatar
import ai.agent44.ui.CloseButton
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.EnterKind
import ai.agent44.ui.EntranceTracker
import ai.agent44.ui.ErrorView
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.GreetingText
import ai.agent44.ui.HorizonAvatar
import ai.agent44.ui.ListColumn
import ai.agent44.ui.LoadingView
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Motion
import ai.agent44.ui.OnlinePill
import ai.agent44.ui.Pill
import ai.agent44.ui.RemoteImage
import ai.agent44.ui.RoundButton
import ai.agent44.ui.enter
import ai.agent44.ui.localBitmap
import ai.agent44.ui.loopProgress
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import ai.agent44.messenger.EmailCapture
import ai.agent44.model.Conversation
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * The header: back, a card with the workspace's logo and name, when the team replies and an
 * "Online" pill while the team (or the AI agent) answers now, then search help and history,
 * like the Flutter SDK's chat.
 */
@Composable
internal fun ChatHeader(settings: MessengerSettings?, onHistory: () -> Unit, onSearchHelp: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val name = settings?.name?.trim()?.ifEmpty { null } ?: scope.strings.get(R.string.a44_chat_title)
    val status = when {
        settings == null -> null
        settings.aiAgentName != null && !settings.teamOnline -> scope.strings.get(R.string.a44_ai_answers_right_away, settings.aiAgentName)
        else -> settings.expectedReply.ifEmpty { null }
    }
    val online = settings != null && (settings.teamOnline || settings.aiAgentName != null)
    // A phone sideways with the keyboard up has room for the messages and the message box only:
    // the header steps aside until the keyboard closes.
    if (keyboardCrowded()) return
    // Like Flutter's chat: the buttons in a row, then the team card on its own row, so the name and
    // reply time get the full width on a phone.
    ContentColumn {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                scope.closeAction()?.let { CloseButton(back = scope.canGoBack(), onClick = it) }
                Spacer(Modifier.weight(1f))
                if (onSearchHelp != null) {
                    RoundButton(Glyphs.search, scope.strings.get(R.string.a44_search_help_tooltip), onSearchHelp)
                    Spacer(Modifier.width(8.dp))
                }
                RoundButton(Glyphs.list, scope.strings.get(R.string.a44_history), onHistory)
            }
            Spacer(Modifier.height(10.dp))
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!settings?.logoUrl.isNullOrEmpty()) {
                        RemoteImage(settings.logoUrl, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), ContentScale.Crop, 160)
                    } else {
                        Avatar(settings?.team?.firstOrNull()?.avatarUrl, name, 40.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            name, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (status != null) Text(status, color = palette.muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (online) {
                        Spacer(Modifier.width(8.dp))
                        OnlinePill(scope.strings.get(R.string.a44_online))
                    }
                }
            }
        }
    }
}

/**
 * Whether the keyboard leaves too little room for a screen's header: it's up and the window is
 * short (a phone sideways). The chat and Ask AI then drop their header so the message box fits.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun keyboardCrowded(): Boolean = WindowInsets.isImeVisible && LocalConfiguration.current.screenHeightDp < 500

/** At the sides of the thread: the message box's own, so bubbles line up with it. */
private val ThreadGutter = 12.dp

@Composable
internal fun ThreadView(
    modifier: Modifier,
    listState: LazyListState,
    entries: List<ChatEntry>,
    settings: MessengerSettings?,
    conversation: Conversation?,
    loading: Boolean,
    loadError: Throwable?,
    onRetryLoad: () -> Unit,
    hasOlder: Boolean,
    loadingOlder: Boolean,
    olderError: Throwable?,
    showIntro: Boolean,
    busyEntry: String?,
    answerError: String?,
    handlers: ThreadHandlers,
) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    if (loadError != null) {
        ErrorView(loadError, modifier.fillMaxSize(), onRetryLoad)
        return
    }
    // Which entries arrive while the thread is open, to animate (M4, M5); never the first load.
    val tracker = remember { EntranceTracker() }
    if (loading) {
        LoadingView(modifier.fillMaxSize())
        return
    }
    val entering = tracker.update(entries.map { it.key })
    val closed = conversation?.isClosed == true
    val typing = if (closed) null else conversation?.typing
    val waitingForTeam = conversation != null && entries.isNotEmpty() && entries.all { it.isFromUser } && !closed && typing == null
    // Reversed: index 0 is the newest, at the bottom.
    val reversed = entries.asReversed()
    val lastUser = entries.indexOfLast { it.isFromUser && it.outgoing == null }
    LazyColumn(modifier.fillMaxWidth(), state = listState, reverseLayout = true, contentPadding = PaddingValues(horizontal = ThreadGutter, vertical = 12.dp)) {
        if (EmailCapture.showsCard(conversation)) item(key = "email") { ListColumn(ThreadGutter) { EmailCard(conversation!!) } }
        if (conversation?.ratingRequested == true) item(key = "rating") { ListColumn(ThreadGutter) { RatingCard(conversation.id) } }
        if (closed) item(key = "closed") { ListColumn(ThreadGutter) { Note(scope.strings.get(R.string.a44_closed_conversation)) } }
        if (answerError != null) item(key = "answer-error") { ListColumn(ThreadGutter) { Note(answerError, palette.danger) } }
        if (typing != null) item(key = "typing") { ListColumn(ThreadGutter) { TypingRow(typing.name, typing.isAgent, if (typing.isAgent) settings?.team?.firstOrNull()?.avatarUrl ?: settings?.logoUrl else null) } }
        if (waitingForTeam) {
            item(key = "first-reply") {
                ListColumn(ThreadGutter) { Note(settings?.expectedReply?.ifEmpty { null } ?: scope.strings.get(R.string.a44_first_reply_note), icon = Glyphs.clock) }
            }
        }
        reversed.forEachIndexed { ri, entry ->
            val i = entries.lastIndex - ri
            val previous = entries.getOrNull(i - 1)
            val next = entries.getOrNull(i + 1)
            val firstOfGroup = previous == null || !previous.sameSpeaker(entry)
            val lastOfGroup = next == null || !next.sameSpeaker(entry)
            val newDay = previous == null || scope.strings.dayLabel(previous.createdAt) != scope.strings.dayLabel(entry.createdAt)
            item(key = entry.key) {
                ListColumn(ThreadGutter) {
                    val delay = entering[entry.key]
                    Column(
                        Modifier.enter(
                            if (entry.isFromUser) EnterKind.MINE else EnterKind.MESSAGE, animate = delay != null, delayMillis = delay ?: 0,
                            origin = TransformOrigin(if (entry.isFromUser) 1f else 0f, 1f),
                        ),
                    ) {
                        if (newDay) DaySeparator(scope.strings.dayLabel(entry.createdAt))
                        Bubble(
                            entry, settings, firstOfGroup, lastOfGroup, showSent = i == lastUser && lastUser == entries.lastIndex,
                            busy = busyEntry == entry.id, handlers = handlers,
                        )
                    }
                }
            }
        }
        if (showIntro) item(key = "intro") { ListColumn(ThreadGutter) { Intro(settings) } }
        if (hasOlder || loadingOlder || olderError != null) {
            item(key = "older") {
                Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    if (olderError != null) {
                        TextButton(onClick = handlers.onRetryOlder) { Text(scope.strings.get(R.string.a44_retry), color = palette.brandText) }
                    } else {
                        CircularProgressIndicator(Modifier.size(20.dp), color = palette.muted, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}

/**
 * Three dots on a 1.2 s loop, each fading 0.35 to 1 and lifting 2dp, 200 ms apart (M6). Still
 * at 0.7 under reduced motion.
 */
@Composable
private fun TypingDots(color: androidx.compose.ui.graphics.Color) {
    val loop = loopProgress(Motion.TYPING_LOOP, LinearEasing, reverse = false, label = "typing")
    val lift = with(LocalDensity.current) { 2.dp.toPx() }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            Box(
                Modifier.size(7.dp).graphicsLayer {
                    if (loop == null) {
                        alpha = 0.7f
                    } else {
                        val (a, up) = Motion.typingDot((loop * Motion.TYPING_LOOP).toInt(), i)
                        alpha = a
                        translationY = -up * lift
                    }
                }.clip(CircleShape).background(color),
            )
        }
    }
}

/** A new conversation's greeting: the team's faces and the intro. */
@Composable
private fun Intro(settings: MessengerSettings?) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (scope.theme.chatStyle.showTeamAvatars && !settings?.team.isNullOrEmpty()) {
            Box(Modifier.padding(bottom = 12.dp)) {
                settings.team.forEachIndexed { i, m -> Avatar(m.avatarUrl, m.name, 44.dp, Modifier.offset(x = (i * 30).dp)) }
                Spacer(Modifier.width((44 + (settings.team.size - 1) * 30).dp))
            }
        }
        val greeting = settings?.greeting?.ifBlank { null }
        if (greeting != null) {
            GreetingText(greeting, color = palette.text, fontSize = 20.sp, textAlign = TextAlign.Center)
        } else {
            Text(scope.strings.get(R.string.a44_start_card_title), color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
        val intro = settings?.intro?.ifBlank { null }
        if (intro != null) {
            Spacer(Modifier.height(6.dp))
            Text(intro, color = palette.muted, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
        if (settings != null && settings.expectedReply.isNotEmpty() && !settings.introMentionsReplyTime) {
            Spacer(Modifier.height(6.dp))
            Text(settings.expectedReply, color = palette.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun DaySeparator(label: String) {
    Text(
        label, Modifier.fillMaxWidth().padding(vertical = 12.dp), color = LocalPalette.current.muted, fontSize = 12.sp,
        fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
    )
}

@Composable
private fun Note(text: String, color: androidx.compose.ui.graphics.Color = LocalPalette.current.muted, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    if (icon == null) {
        Text(text, Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 16.dp), color = color, fontSize = 13.sp, textAlign = TextAlign.Center)
        return
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(icon, 15.dp, color)
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
    }
}

/** One bubble, with the speaker's name over a group and their avatar beside its last bubble. */
@Composable
private fun Bubble(
    entry: ChatEntry,
    settings: MessengerSettings?,
    firstOfGroup: Boolean,
    lastOfGroup: Boolean,
    showSent: Boolean,
    busy: Boolean,
    handlers: ThreadHandlers,
) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val style = scope.theme.chatStyle
    val mine = entry.isFromUser
    val radius = style.bubbleRadius.dp
    val tail = style.tailRadius.dp
    val shape = if (mine) {
        RoundedCornerShape(radius, radius, if (lastOfGroup) tail else radius, radius)
    } else {
        RoundedCornerShape(radius, radius, radius, if (lastOfGroup) tail else radius)
    }
    val background = if (mine) style.userBubbleColor?.let { androidx.compose.ui.graphics.Color(it) } ?: palette.brandTint
    else style.teamBubbleColor?.let { androidx.compose.ui.graphics.Color(it) } ?: palette.card
    val textColor = palette.text
    val content = entry.content
    val quickReplies = content is PickerContent && content.isQuickReplies
    val hasBubbleText = entry.body.isNotBlank() && (content == null || content is TextContent || quickReplies)
    val time = scope.strings.time(entry.createdAt)
    // 70% while on its way, 100% over 120 ms once sent (M5).
    val sending = entry.outgoing != null && !entry.outgoing.isFailed
    val opacity by animateFloatAsState(if (sending) Motion.SENDING_ALPHA else 1f, tween(Motion.MICRO), label = "sending")
    Column(Modifier.fillMaxWidth().padding(top = if (firstOfGroup) 10.dp else 2.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (!mine && firstOfGroup) SpeakerName(entry, settings, time)
        Row(Modifier.graphicsLayer { alpha = opacity }, verticalAlignment = Alignment.Bottom) {
            if (!mine) {
                Box(Modifier.width(36.dp)) {
                    if (lastOfGroup) {
                        // The AI agent is the Horizon character (Horizon.kt); people keep their photo or initial.
                        if (entry.isAiAgent) HorizonAvatar(palette.brand, 28.dp)
                        else Avatar(entry.authorAvatarUrl, entry.authorName ?: settings?.name, 28.dp)
                    }
                }
            }
            // Cards to swipe through have the whole column; everything else is a bubble's width.
            Column(if (content is CarouselContent) Modifier else Modifier.widthIn(max = 320.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (hasBubbleText || entry.attachments.isNotEmpty()) {
                    Surface(
                        shape = shape,
                        color = background,
                        border = if (mine) null else BorderStroke(1.dp, palette.border),
                        modifier = Modifier.alpha(if (entry.outgoing?.isFailed == true) 0.7f else 1f),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            entry.attachments.forEach { AttachmentView(it, entry.localImages[it.id]) }
                            if (hasBubbleText) LinkedText(entry.body, textColor, entry.sources)
                        }
                    }
                }
                // Quick replies are chips over the message box (QuickReplies), not in the message.
                if (content != null && content !is TextContent && !quickReplies) {
                    Spacer(Modifier.height(if (hasBubbleText) 6.dp else 0.dp))
                    RichContent(entry, content, busy, handlers)
                }
                if (entry.sources.isNotEmpty()) Sources(entry)
            }
        }
        // Under the user's messages: "Sending…" on its way, then the time under a group's
        // last one ("Sent · 10:42" under the newest), as in the Flutter SDK.
        val outgoing = entry.outgoing
        when {
            outgoing != null && outgoing.isFailed -> Box(Modifier.enter(EnterKind.FADE)) { FailedRow(entry, handlers) }
            outgoing != null -> Status(scope.strings.get(R.string.a44_sending))
            showSent -> Status(scope.strings.get(R.string.a44_sent_at, time))
            mine && lastOfGroup && !entry.isLocal -> Status(time)
        }
    }
}

@Composable
private fun SpeakerName(entry: ChatEntry, settings: MessengerSettings?, time: String) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val name = entry.authorName ?: settings?.aiAgentName ?: settings?.name ?: scope.strings.get(R.string.a44_support)
    val workspace = settings?.name?.ifEmpty { null }
    Row(Modifier.padding(start = 36.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (entry.isAiAgent) {
            Spacer(Modifier.width(6.dp))
            Pill(scope.strings.get(R.string.a44_ai_label))
        } else if (workspace != null && entry.author == MessageAuthor.TEAMMATE && name != workspace) {
            Spacer(Modifier.width(4.dp))
            Text(
                scope.strings.get(R.string.a44_from_workspace, workspace), color = palette.muted, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(time, color = palette.muted, fontSize = 11.sp)
    }
}

@Composable
private fun Status(text: String) {
    Text(text, Modifier.padding(top = 4.dp, end = 4.dp), color = LocalPalette.current.muted, fontSize = 11.sp)
}

@Composable
private fun FailedRow(entry: ChatEntry, handlers: ThreadHandlers) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val outgoing = entry.outgoing ?: return
    val reason = if (outgoing.hasError && !outgoing.retryable) scope.describe(outgoing.error!!) else scope.strings.get(R.string.a44_not_sent)
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(top = 4.dp)) {
        Text(reason, color = palette.danger, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row {
            if (outgoing.retryable) TextButton(onClick = { handlers.onRetry(entry) }) { Text(scope.strings.get(R.string.a44_retry), color = palette.brandText, fontSize = 13.sp) }
            TextButton(onClick = { handlers.onDiscard(entry) }) { Text(scope.strings.get(R.string.a44_delete_unsent), color = palette.muted, fontSize = 13.sp) }
        }
    }
}

private val urlPattern = Regex("""(https?://[^\s<>"']+[^\s<>"'.,;:!?)\]])|(\[(\d{1,2})])""")

/** Message text with its links tappable (only those the SDK opens) and `[n]` citations linking to their sources. */
@Composable
private fun LinkedText(body: String, color: androidx.compose.ui.graphics.Color, sources: List<ai.agent44.model.MessageSource>) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val linkStyle = TextLinkStyles(SpanStyle(color = palette.brandText, textDecoration = TextDecoration.Underline))
    val text: AnnotatedString = buildAnnotatedString {
        var last = 0
        for (m in urlPattern.findAll(body)) {
            append(body.substring(last, m.range.first))
            val url = m.groupValues[1]
            if (url.isNotEmpty()) {
                withLink(LinkAnnotation.Clickable(url, linkStyle) { scope.openLink(url) }) { append(url) }
            } else {
                val n = m.groupValues[3].toIntOrNull()
                val source = sources.firstOrNull { it.n == n }
                if (source != null) {
                    withLink(LinkAnnotation.Clickable("source-$n", linkStyle) { openSource(scope, source.url) }) { append(m.value) }
                } else {
                    append(m.value)
                }
            }
            last = m.range.last + 1
        }
        append(body.substring(last))
    }
    Text(text, color = color, fontSize = 15.sp, lineHeight = 21.sp)
}

private fun openSource(scope: ai.agent44.ui.UiScope, url: String) {
    val article = ai.agent44.model.publicArticleId(url)
    if (article != null) scope.push(ai.agent44.ui.Route.Article(article, url = url)) else scope.openLink(url)
}

@Composable
private fun Sources(entry: ChatEntry) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Column(Modifier.padding(top = 6.dp)) {
        Text(scope.strings.get(R.string.a44_sources), color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        entry.sources.sortedBy { it.n }.forEach { s ->
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { openSource(scope, s.url) }.padding(vertical = 4.dp)
                    .semantics(mergeDescendants = true) { contentDescription = scope.strings.get(R.string.a44_citation_with_title, s.n, s.title) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("[${s.n}]", color = palette.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(s.title.ifEmpty { s.url }, color = palette.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun AttachmentView(attachment: ai.agent44.model.Attachment, local: ByteArray?) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    if (attachment.isImage) {
        val bitmap = remember(local) { localBitmap(local, 720) }
        val modifier = Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = attachment.url.isNotEmpty(), role = Role.Image) { scope.openLink(attachment.url) }
        if (bitmap != null) {
            Image(bitmap, attachment.name, modifier, contentScale = ContentScale.Fit)
        } else {
            RemoteImage(
                attachment.url.ifEmpty { null }, attachment.name, modifier, ContentScale.Fit, 720,
                placeholder = { Box(Modifier.size(200.dp, 140.dp).background(palette.chip)) },
            )
        }
    } else {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(palette.chip)
                .clickable(enabled = attachment.url.isNotEmpty(), role = Role.Button) { scope.openLink(attachment.url) }.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ai.agent44.ui.GlyphIcon(Glyphs.document, 20.dp, palette.muted)
            Spacer(Modifier.width(8.dp))
            Text(attachment.name, color = palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The AI agent asking the user to confirm an action: Confirm and Cancel while it's open, then how it went. */
@Composable
private fun ConfirmCard(card: ConfirmContent, busy: Boolean, decide: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    val strings = LocalScope.current.strings
    val outcome = when (card.status) {
        ConfirmStatus.WAITING -> if (card.isOpen()) null else strings.get(R.string.a44_confirm_expired)
        ConfirmStatus.CONFIRMED -> strings.get(R.string.a44_confirm_working)
        ConfirmStatus.DONE -> strings.get(R.string.a44_confirm_done)
        ConfirmStatus.FAILED -> strings.get(R.string.a44_confirm_failed)
        ConfirmStatus.CANCELLED -> strings.get(R.string.a44_confirm_cancelled)
        ConfirmStatus.EXPIRED -> strings.get(R.string.a44_confirm_expired)
    }
    // TalkBack hears how it went when it changes while the card is on screen (Confirm tapped,
    // then done or failed): the status text replaces the buttons, so a live region alone
    // isn't read out reliably. Not on first showing: the card reads that itself.
    val view = LocalView.current
    var announced by remember { mutableStateOf(outcome) }
    LaunchedEffect(outcome) {
        if (outcome != null && outcome != announced) {
            @Suppress("DEPRECATION") // Still the way to read out an event that has no view of its own on API 36.
            view.announceForAccessibility(outcome)
        }
        announced = outcome
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(card.title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            if (card.body.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(card.body, color = palette.muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            if (outcome == null) {
                ai.agent44.ui.StrongButton(card.confirmLabel, icon = null, enabled = !busy, modifier = Modifier.defaultMinSize(minHeight = 44.dp)) {
                    decide(true)
                }
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.card,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(enabled = !busy, role = Role.Button) { decide(false) },
                ) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Text(card.cancelLabel, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Text(outcome, color = palette.muted, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
}

/** Pickers, fields, carousels, files, GIFs and audio. */
@Composable
private fun RichContent(entry: ChatEntry, content: ai.agent44.model.MessageContent, busy: Boolean, handlers: ThreadHandlers) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    when (content) {
        is PickerContent -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (content.text.isNotBlank()) TeamCard { Text(content.text, color = palette.text, fontSize = 15.sp) }
            val chosen = content.selected
            content.choices.forEach { choice ->
                val selected = choice.selected
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) palette.brand else palette.card,
                    border = BorderStroke(1.dp, if (selected) palette.brand else palette.border),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                        .clickable(enabled = chosen == null && !busy, role = Role.Button) { handlers.onChoose(entry, content, choice) }
                        .semantics { this.selected = selected },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        choice.icon?.let { Text(it, fontSize = 15.sp); Spacer(Modifier.width(8.dp)) }
                        Text(choice.label, color = if (selected) palette.onBrand else palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = palette.muted, strokeWidth = 2.dp)
        }
        is FieldContent -> TeamCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (content.text.isNotBlank()) Text(content.text, color = palette.text, fontSize = 15.sp)
                val answer = content.value
                if (answer != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyphs.check, 16.dp, palette.brandText)
                        Spacer(Modifier.width(6.dp))
                        Text(answer, color = palette.text, fontSize = 15.sp)
                    }
                } else {
                    var value by rememberSaveable(entry.id) { mutableStateOf("") }
                    var invalid by rememberSaveable(entry.id) { mutableStateOf(false) }
                    val placeholder = content.explain.ifBlank { if (content.isEmail) scope.strings.get(R.string.a44_email_capture_hint) else "" }
                    OutlinedTextField(
                        value = value, onValueChange = { value = it; invalid = false }, singleLine = true, enabled = !busy,
                        placeholder = { Text(placeholder, color = palette.muted) },
                        isError = invalid,
                        keyboardOptions = if (content.isEmail) EMAIL_KEYBOARD else KeyboardOptions.Default,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border),
                        modifier = Modifier.fillMaxWidth().then(if (content.isEmail) Modifier.semantics { contentType = ContentType.EmailAddress } else Modifier),
                    )
                    if (invalid) Text(scope.strings.get(R.string.a44_email_capture_invalid), color = palette.danger, fontSize = 13.sp)
                    ai.agent44.ui.StrongButton(scope.strings.get(R.string.a44_submit), icon = null, enabled = value.isNotBlank() && !busy) {
                        if (content.isEmail && !EmailCapture.looksLikeEmail(value)) {
                            invalid = true
                        } else {
                            handlers.onSubmitField(entry, content, value.trim())
                        }
                    }
                }
            }
        }
        is CarouselContent -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (content.text.isNotBlank()) Box(Modifier.widthIn(max = 320.dp)) { TeamCard { Text(content.text, color = palette.text, fontSize = 15.sp) } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(content.targets) { target ->
                    Surface(Modifier.width(240.dp), shape = RoundedCornerShape(16.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
                        Column {
                            target.image?.let { RemoteImage(it, null, Modifier.fillMaxWidth().height(130.dp), ContentScale.Crop, 720) }
                            Column(Modifier.padding(12.dp)) {
                                Text(target.title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                if (target.description.isNotBlank()) Text(target.description, color = palette.muted, fontSize = 13.sp, maxLines = 3)
                                target.actions.forEach { a ->
                                    TextButton(onClick = { scope.openLink(a.url) }) { Text(a.label, color = palette.brandText, fontWeight = FontWeight.SemiBold) }
                                }
                            }
                        }
                    }
                }
            }
        }
        is ConfirmContent -> ConfirmCard(content, busy) { yes -> handlers.onConfirm(entry, content, yes) }
        is FileContent -> LinkCard(Glyphs.document, content.name) { scope.openLink(content.url) }
        is AnimationContent -> RemoteImage(
            content.url, scope.strings.get(R.string.a44_gif), Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(12.dp)), ContentScale.Fit, 720,
            placeholder = { Box(Modifier.size(200.dp, 140.dp).background(palette.chip)) },
        )
        is AudioContent -> LinkCard(Glyphs.play, if (content.duration > 0) "${content.duration / 60}:${"%02d".format(content.duration % 60)}" else scope.strings.get(R.string.a44_attach_file)) {
            scope.openLink(content.url)
        }
        is TextContent -> Unit
    }
}

@Composable
private fun TeamCard(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Surface(shape = RoundedCornerShape(18.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { content() }
    }
}

@Composable
private fun LinkCard(glyph: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Surface(shape = RoundedCornerShape(14.dp), color = palette.card, border = BorderStroke(1.dp, palette.border), modifier = Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(glyph, 20.dp, palette.brandText)
            Spacer(Modifier.width(8.dp))
            Text(label, color = palette.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** While someone writes a reply: the AI agent's eyes scanning, or three dots for a person. */
@Composable
private fun TypingRow(name: String, isAgent: Boolean, avatarUrl: String?) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val label = scope.strings.get(R.string.a44_typing, if (isAgent) "$name (${scope.strings.get(R.string.a44_ai_label)})" else name)
    Row(
        // Pops in (M6, M7); the announcement doesn't wait for it.
        Modifier.fillMaxWidth().padding(top = 10.dp).enter(EnterKind.POP, origin = TransformOrigin(0f, 1f))
            .semantics(mergeDescendants = true) { contentDescription = label; liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.Bottom,
    ) {
        Box(Modifier.width(36.dp)) { if (!isAgent) Avatar(avatarUrl, name, 28.dp) }
        Surface(shape = RoundedCornerShape(18.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
            // The AI agent answering: its eyes scanning. A person writing: three dots.
            if (isAgent) {
                HorizonAvatar(palette.brand, 28.dp, scan = true, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                return@Surface
            }
            TypingDots(palette.muted)
        }
    }
}

/** "How did we do?": 1–5 stars and an optional comment, for a closed conversation. */
private val EMAIL_KEYBOARD = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email)

/** "Get the reply by email": asks for an address while agent44 has none, then says where replies go. */
@Composable
private fun EmailCard(conversation: Conversation) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    val id = conversation.id
    var saved by remember(id) { mutableStateOf(EmailCapture.saved(id)) }
    var email by rememberSaveable(id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var dismissed by remember(id) { mutableStateOf(false) }
    if (dismissed) return
    val done = saved
    if (done != null) {
        val line = scope.strings.get(if (done.confirmed) R.string.a44_email_capture_saved_confirmed else R.string.a44_email_capture_saved, done.email)
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Note(line, icon = Glyphs.mail) }
        return
    }
    val invalid = scope.strings.get(R.string.a44_email_capture_invalid)
    fun save() {
        if (sending) return
        if (!EmailCapture.looksLikeEmail(email)) {
            error = invalid
            return
        }
        coroutines.launch {
            sending = true
            error = null
            try {
                val result = scope.client.conversations.saveEmail(id, email)
                EmailCapture.remember(id, result)
                saved = result
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if ((e as? ai.agent44.core.Agent44Exception)?.statusCode == 422) invalid else scope.describe(e)
            } finally {
                sending = false
            }
        }
    }
    Surface(Modifier.fillMaxWidth().padding(vertical = 10.dp), shape = RoundedCornerShape(16.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    scope.strings.get(R.string.a44_email_capture_title), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(top = 8.dp).semantics { heading() },
                )
                val dismissLabel = scope.strings.get(R.string.a44_email_capture_dismiss)
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .clickable(role = Role.Button) { EmailCapture.dismiss(id); dismissed = true }
                        .semantics { contentDescription = dismissLabel },
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyphs.close, 18.dp, palette.muted) }
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(scope.strings.get(R.string.a44_email_capture_body), color = palette.muted, fontSize = 14.sp)
                val label = scope.strings.get(R.string.a44_email_capture_label)
                OutlinedTextField(
                    value = email, onValueChange = { email = it; error = null }, singleLine = true, enabled = !sending,
                    placeholder = { Text(scope.strings.get(R.string.a44_email_capture_hint), color = palette.muted) },
                    isError = error != null,
                    keyboardOptions = EMAIL_KEYBOARD.copy(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress; contentDescription = label },
                )
                error?.let { Text(it, color = palette.danger, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                ai.agent44.ui.StrongButton(scope.strings.get(R.string.a44_email_capture_save), icon = null, enabled = email.isNotBlank() && !sending) { save() }
            }
        }
    }
}

@Composable
private fun RatingCard(conversationId: String) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    var rating by rememberSaveable { mutableIntStateOf(0) }
    var comment by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxWidth().padding(vertical = 10.dp), shape = RoundedCornerShape(16.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (done) {
                Text(scope.strings.get(R.string.a44_rate_thanks), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                return@Column
            }
            Text(scope.strings.get(R.string.a44_rate_title), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row {
                for (n in 1..5) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { rating = n }
                            .semantics { contentDescription = scope.strings.get(R.string.a44_rating_star, n, 5); selected = rating == n },
                        contentAlignment = Alignment.Center,
                    ) { GlyphIcon(if (n <= rating) Glyphs.star else Glyphs.starOutline, 30.dp, if (n <= rating) androidx.compose.ui.graphics.Color(0xFFF5B82E) else palette.muted) }
                }
            }
            if (rating > 0) {
                OutlinedTextField(
                    comment, { comment = it }, Modifier.fillMaxWidth(), placeholder = { Text(scope.strings.get(R.string.a44_rate_comment_hint), color = palette.muted) },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border),
                )
                error?.let { Text(it, color = palette.danger, fontSize = 13.sp) }
                ai.agent44.ui.StrongButton(scope.strings.get(R.string.a44_rate_submit), icon = null, enabled = !sending) {
                    coroutines.launch {
                        sending = true
                        error = null
                        try {
                            scope.client.conversations.rate(conversationId, rating, comment)
                            done = true
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = scope.describe(e)
                        } finally {
                            sending = false
                        }
                    }
                }
            }
        }
    }
}

