package ai.agent44.ui.engagement

import ai.agent44.Agent44
import ai.agent44.R
import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Exception
import ai.agent44.core.isAllowedCampaignLink
import ai.agent44.core.isAllowedContentLink
import ai.agent44.core.sdkError
import ai.agent44.core.launchExternal
import ai.agent44.core.sdkLog
import ai.agent44.engagement.resolveStoreLink
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageAction
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.InAppMessageKind
import ai.agent44.model.InAppMessageStyle
import ai.agent44.model.InAppSurveyKind
import ai.agent44.ui.Avatar
import ai.agent44.ui.BrandButton
import ai.agent44.ui.BrandGradient
import ai.agent44.ui.DocView
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.QuietButton
import ai.agent44.ui.RemoteImage
import ai.agent44.ui.Route
import ai.agent44.ui.UiScope
import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.sign

/** Behind sheets, modals and chat messages: the app, dimmed a little. */
private val Barrier = Color(0x66000000)

/** Runs the primary button's action. Returns true when the message should close. */
internal fun runPrimaryAction(scope: UiScope, message: InAppMessage): Boolean {
    when (message.primary.action) {
        InAppMessageAction.DISMISS -> return true
        InAppMessageAction.URL -> {
            val link = message.primary.url
            if (link != null && isAllowedContentLink(link, scope.deepLinkSchemes)) launchExternal(scope.context, link.trim())
            else sdkLog("agent44: ignored the link of in-app message ${message.id}: $link")
            return true
        }
        InAppMessageAction.DEEP_LINK -> {
            val link = message.primary.url
            // Only the app's own schemes (and https): never whatever a message names.
            if (link != null && isAllowedCampaignLink(link, scope.deepLinkSchemes)) launchExternal(scope.context, link.trim())
            else sdkLog("agent44: ignored the deep link of in-app message ${message.id}: only the deepLinkSchemes given to configure are opened.")
            return true
        }
        InAppMessageAction.REQUEST_PUSH -> {
            askForNotifications(scope.context)
            return true
        }
        InAppMessageAction.OPEN_STORE -> {
            resolveStoreLink(scope.client.device, message.storeUrl)?.let { launchExternal(scope.context, it) }
            return message.kind != InAppMessageKind.FORCE_UPDATE
        }
        InAppMessageAction.OPEN_CHAT -> {
            // A new chat, as the messenger's "New message": the first message opens the conversation.
            Agent44.open(scope.context, Route.NewConversation(null))
            return true
        }
        InAppMessageAction.OPEN_CHANGELOG -> {
            message.entry?.let { Agent44.open(scope.context, Route.ChangelogEntry(it.id, it.title)) }
            return true
        }
    }
}

/** Whether notifications from this app are allowed right now. */
internal fun notificationsAllowed(context: Context): Boolean = try {
    (context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.areNotificationsEnabled() ?: false
} catch (e: Exception) {
    false
}

/**
 * Whether the SDK can show the system's notification prompt: Android 13 and up, in an app
 * whose manifest asks for `POST_NOTIFICATIONS` (Firebase Messaging adds it). Below 13
 * there is no prompt: notifications are allowed until the user turns them off.
 */
internal fun canAskForNotifications(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    return try {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        info.requestedPermissions?.contains(Manifest.permission.POST_NOTIFICATIONS) == true
    } catch (e: Exception) {
        false
    }
}

/** Shows the system's notification prompt over the app's activity. The app hears the answer as for any permission. */
internal fun askForNotifications(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || notificationsAllowed(context)) return
    var host: Context? = context
    while (host is ContextWrapper && host !is Activity) host = host.baseContext
    // The message's own screen is closing: ask from the app's activity under it when there is one.
    val activity = Agent44.currentActivity?.takeIf { it !is ai.agent44.ui.Agent44OverlayActivity } ?: host as? Activity ?: Agent44.currentActivity
    if (activity == null) {
        sdkLog("agent44: couldn't ask for notification permission: no activity is on screen.")
        return
    }
    try {
        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST_CODE)
    } catch (e: Exception) {
        sdkError(Agent44ErrorContext.IN_APP_MESSAGES, e, "agent44: asking for notification permission failed: $e")
    }
}

private const val NOTIFICATION_REQUEST_CODE = 0x4444

/**
 * An in-app message over the app (drawn in the SDK's overlay activity, or as a banner on
 * the app's window). [onEvent] reports what the viewer did; [close] takes it away.
 */
@Composable
internal fun InAppMessageContent(message: InAppMessage, storeLink: String?, onEvent: (InAppMessageEvent) -> Unit, close: () -> Unit) {
    when {
        message.kind == InAppMessageKind.FORCE_UPDATE -> ForceUpdate(message, storeLink ?: "", onEvent)
        message.kind == InAppMessageKind.CHAT -> Dimmed(dismissible = true, onDismiss = { onEvent(InAppMessageEvent.DISMISSED); close() }) {
            ChatMessage(message, onEvent, close)
        }
        message.kind == InAppMessageKind.SURVEY && message.survey != null -> {
            // A question needs room for its answer: a sheet, or a modal when asked for.
            val sheet = message.style != InAppMessageStyle.MODAL
            Dimmed(message.dismissible, { onEvent(InAppMessageEvent.DISMISSED); close() }, bottom = sheet) {
                SurveyCard(message, sheet, onEvent, close)
            }
        }
        else -> {
            val dismiss = { onEvent(InAppMessageEvent.DISMISSED); close() }
            Dimmed(message.dismissible, dismiss, bottom = message.style == ai.agent44.model.InAppMessageStyle.SHEET) {
                MessageCard(message, sheet = message.style == ai.agent44.model.InAppMessageStyle.SHEET, onEvent = onEvent, close = close)
            }
        }
    }
}

@Composable
private fun Dimmed(dismissible: Boolean, onDismiss: () -> Unit, bottom: Boolean = false, content: @Composable () -> Unit) {
    BackHandler { if (dismissible) onDismiss() }
    Box(
        Modifier.fillMaxSize().background(Barrier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (dismissible) onDismiss() }
            .imePadding(),
        contentAlignment = if (bottom) Alignment.BottomCenter else Alignment.Center,
    ) {
        // Inside the status bar, cutout and gesture area, so a long message scrolls in the card instead of
        // running under them (a sheet keeps its bottom edge and pads its own content for the navigation bar).
        val safe = if (bottom) WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else WindowInsets.safeDrawing
        Box(Modifier.windowInsetsPadding(safe).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) { content() }
    }
}

/** A modal or sheet: image, title, body (What's New: the update itself), and the buttons. */
@Composable
private fun MessageCard(message: InAppMessage, sheet: Boolean, onEvent: (InAppMessageEvent) -> Unit, close: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val shape = if (sheet) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(24.dp)
    Surface(
        Modifier.widthIn(max = if (sheet) 640.dp else 520.dp).fillMaxWidth().padding(if (sheet) 0.dp else 24.dp).semantics { paneTitle = message.title },
        shape = shape, color = palette.card,
    ) {
        Box {
            BrandGradient(Modifier.fillMaxWidth().height(160.dp))
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(max = 640.dp).padding(24.dp).let { if (sheet) it.navigationBarsPadding() else it },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                message.imageUrl?.let { RemoteImage(message.media.resolve(it, 1024) ?: it, null, Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(bottom = 4.dp), ContentScale.Fit, 1024) }
                if (message.kind == InAppMessageKind.RECOMMENDED_UPDATE && message.latestVersion != null) {
                    Text(scope.strings.get(R.string.a44_version, message.latestVersion), color = palette.brandText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                val entry = message.entry
                Text(message.title.ifEmpty { entry?.title.orEmpty() }, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                if (message.body.isNotBlank()) Text(message.body, color = palette.muted, fontSize = 15.sp, lineHeight = 22.sp)
                if (entry != null && !entry.doc.isEmpty && message.primary.action != InAppMessageAction.OPEN_CHANGELOG) DocView(entry.doc, message.media)
                Spacer(Modifier.height(4.dp))
                BrandButton(message.primary.label) {
                    onEvent(InAppMessageEvent.CLICKED)
                    if (runPrimaryAction(scope, message)) close()
                }
                message.secondary?.let { secondary ->
                    QuietButton(secondary.label, Modifier.fillMaxWidth()) {
                        onEvent(InAppMessageEvent.DISMISSED)
                        close()
                    }
                }
            }
            if (message.dismissible) {
                IconButton(
                    onClick = { onEvent(InAppMessageEvent.DISMISSED); close() },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = palette.chip),
                ) { GlyphIcon(Glyphs.close, 18.dp, palette.text, scope.strings.get(R.string.a44_close)) }
            }
        }
    }
}

/** The store page a happy rating is offered. Google Play has no review link of its own: its page shows the rating box. */
internal fun storeReviewLink(store: String): String = store

/**
 * A survey: the question, its answer (a 0 to 10 scale, stars, options or a text box), an
 * optional comment, and Send. The answer goes to agent44 before the card closes; a failure
 * stays on the card to try again. After a rating at or above the survey's `storeThreshold`,
 * the card offers the app's store page instead of closing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SurveyCard(message: InAppMessage, sheet: Boolean, onEvent: (InAppMessageEvent) -> Unit, close: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    val survey = message.survey ?: return
    var score by remember { mutableStateOf<Int?>(null) }
    var choice by remember { mutableStateOf<Int?>(null) }
    var comment by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var storeLink by remember { mutableStateOf<String?>(null) }
    val answered = when (survey.kind) {
        InAppSurveyKind.NPS, InAppSurveyKind.RATING -> score != null
        InAppSurveyKind.CHOICE -> choice != null
        InAppSurveyKind.TEXT -> comment.isNotBlank()
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border)
    val shape = if (sheet) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(24.dp)
    Surface(
        Modifier.widthIn(max = if (sheet) 640.dp else 520.dp).fillMaxWidth().padding(if (sheet) 0.dp else 24.dp).semantics { paneTitle = message.title },
        shape = shape, color = palette.card,
    ) {
        Box {
            BrandGradient(Modifier.fillMaxWidth().height(160.dp))
            Column(
                Modifier.verticalScroll(rememberScrollState()).heightIn(max = 640.dp).padding(24.dp).let { if (sheet) it.navigationBarsPadding() else it },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val store = storeLink
                if (store != null) {
                    Text(scope.strings.get(R.string.a44_survey_store_title), color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 40.dp).semantics { heading() })
                    Text(scope.strings.get(R.string.a44_survey_store_body), color = palette.muted, fontSize = 15.sp, lineHeight = 22.sp)
                    Spacer(Modifier.height(4.dp))
                    BrandButton(scope.strings.get(R.string.a44_survey_rate_on_store)) {
                        launchExternal(scope.context, store)
                        close()
                    }
                    QuietButton(scope.strings.get(R.string.a44_not_now), Modifier.fillMaxWidth()) { close() }
                    return@Column
                }
                Text(message.title, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 40.dp).semantics { heading() })
                if (message.body.isNotBlank()) Text(message.body, color = palette.muted, fontSize = 15.sp, lineHeight = 22.sp)
                when (survey.kind) {
                    InAppSurveyKind.NPS -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (n in 0..10) {
                                val on = score == n
                                Box(
                                    Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                                        .background(if (on) palette.strong else palette.card, RoundedCornerShape(12.dp))
                                        .border(1.dp, if (on) palette.strong else palette.border, RoundedCornerShape(12.dp))
                                        .clickable(role = Role.Button) { score = n }
                                        .semantics { contentDescription = scope.strings.get(R.string.a44_survey_score, n, 10); selected = on },
                                    contentAlignment = Alignment.Center,
                                ) { Text("$n", color = if (on) palette.onStrong else palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("0: " + scope.strings.get(R.string.a44_survey_not_likely), color = palette.muted, fontSize = 13.sp)
                            Text("10: " + scope.strings.get(R.string.a44_survey_very_likely), color = palette.muted, fontSize = 13.sp)
                        }
                    }
                    InAppSurveyKind.RATING -> Row {
                        for (n in 1..5) {
                            val on = (score ?: 0) >= n
                            IconButton(
                                onClick = { score = n },
                                modifier = Modifier.size(48.dp).semantics { contentDescription = scope.strings.get(R.string.a44_rating_star, n, 5); selected = on },
                            ) { GlyphIcon(if (on) Glyphs.star else Glyphs.starOutline, 30.dp, if (on) palette.brand else palette.muted) }
                        }
                    }
                    InAppSurveyKind.CHOICE -> survey.options.forEachIndexed { i, option ->
                        val on = choice == i
                        Box(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                .background(if (on) palette.strong else palette.card, RoundedCornerShape(14.dp))
                                .border(1.dp, if (on) palette.strong else palette.border, RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { choice = i }
                                .semantics { selected = on }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) { Text(option, color = if (on) palette.onStrong else palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    }
                    InAppSurveyKind.TEXT -> OutlinedTextField(
                        comment, { comment = it.take(1000) }, Modifier.fillMaxWidth(), enabled = !sending, minLines = 3, maxLines = 6,
                        placeholder = { Text(scope.strings.get(R.string.a44_survey_answer_hint), color = palette.muted) }, colors = fieldColors,
                    )
                }
                if (survey.comment && survey.kind != InAppSurveyKind.TEXT) {
                    OutlinedTextField(
                        comment, { comment = it.take(1000) }, Modifier.fillMaxWidth(), enabled = !sending, maxLines = 4,
                        placeholder = { Text(scope.strings.get(R.string.a44_survey_comment_hint), color = palette.muted) }, colors = fieldColors,
                    )
                }
                error?.let { Text(it, color = palette.danger, fontSize = 13.sp) }
                Spacer(Modifier.height(4.dp))
                BrandButton(message.primary.label.ifBlank { scope.strings.get(R.string.a44_send) }, enabled = answered && !sending) {
                    coroutines.launch {
                        sending = true
                        error = null
                        try {
                            scope.client.engagement.respondToSurvey(message.id, score, choice, comment)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (e !is Agent44Exception || !e.isNetworkError) {
                                sdkError(Agent44ErrorContext.IN_APP_MESSAGES, e, "agent44: sending the answer to survey ${message.id} failed: $e")
                            }
                            error = scope.describe(e)
                            sending = false
                            return@launch
                        }
                        onEvent(InAppMessageEvent.CLICKED)
                        sending = false
                        // A happy rating is offered the store page; anything lower stays with the team.
                        val threshold = survey.storeThreshold
                        val given = score
                        val store = if (threshold != null && given != null && given >= threshold) resolveStoreLink(scope.client.device, message.storeUrl) else null
                        if (store == null) close() else storeLink = storeReviewLink(store)
                    }
                }
                if (message.secondary != null && message.dismissible) {
                    QuietButton(message.secondary.label, Modifier.fillMaxWidth()) {
                        onEvent(InAppMessageEvent.DISMISSED)
                        close()
                    }
                }
            }
            if (message.dismissible || storeLink != null) {
                IconButton(
                    onClick = {
                        if (storeLink == null) onEvent(InAppMessageEvent.DISMISSED)
                        close()
                    },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = palette.chip),
                ) { GlyphIcon(Glyphs.close, 18.dp, palette.text, scope.strings.get(R.string.a44_close)) }
            }
        }
    }
}

/** A force update: a full-screen page with "Update now", and "Contact support" for anyone who can't. */
@Composable
private fun ForceUpdate(message: InAppMessage, storeLink: String, onEvent: (InAppMessageEvent) -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    BackHandler { /* not dismissible */ }
    Box(Modifier.fillMaxSize().background(palette.page)) {
        BrandGradient(Modifier.fillMaxWidth().height(360.dp))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp).semantics { paneTitle = message.title },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 520.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(48.dp))
                message.imageUrl?.let { RemoteImage(message.media.resolve(it, 1024) ?: it, null, Modifier.size(120.dp), ContentScale.Fit, 512) }
                    ?: GlyphIcon(Glyphs.download, 56.dp, palette.brandText)
                Spacer(Modifier.height(24.dp))
                Text(message.title, color = palette.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                if (message.body.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(message.body, color = palette.muted, fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
                }
            }
            Column(Modifier.widthIn(max = 520.dp)) {
                BrandButton(message.primary.label.ifBlank { scope.strings.get(R.string.a44_update_now) }) {
                    onEvent(InAppMessageEvent.CLICKED)
                    launchExternal(scope.context, storeLink)
                }
                QuietButton(scope.strings.get(R.string.a44_contact_support), Modifier.fillMaxWidth()) { Agent44.openChat(scope.context) }
            }
        }
    }
}

/** A chat message from a teammate, with a box to reply: the reply opens a conversation. */
@Composable
private fun ChatMessage(message: InAppMessage, onEvent: (InAppMessageEvent) -> Unit, close: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    var reply by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val sender = message.sender
    Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(24.dp), shape = RoundedCornerShape(24.dp), color = palette.card, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(sender?.avatarUrl, sender?.name, 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(sender?.name.orEmpty(), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    scope.settings?.name?.takeIf { it.isNotEmpty() }?.let { Text(scope.strings.get(R.string.a44_from_workspace, it), color = palette.muted, fontSize = 13.sp) }
                }
                IconButton(onClick = { onEvent(InAppMessageEvent.DISMISSED); close() }, modifier = Modifier.size(40.dp), colors = IconButtonDefaults.iconButtonColors(containerColor = palette.chip)) {
                    GlyphIcon(Glyphs.close, 18.dp, palette.text, scope.strings.get(R.string.a44_close))
                }
            }
            if (message.title.isNotBlank()) Text(message.title, color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (message.body.isNotBlank()) Text(message.body, color = palette.text, fontSize = 15.sp, lineHeight = 22.sp)
            error?.let { Text(it, color = palette.danger, fontSize = 13.sp) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    reply, { reply = it }, Modifier.weight(1f), enabled = !sending,
                    placeholder = { Text(scope.strings.get(R.string.a44_reply_hint), color = palette.muted) },
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border),
                )
                Spacer(Modifier.width(8.dp))
                if (sending) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = palette.brand, strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = {
                        val body = reply.trim()
                        if (body.isEmpty()) return@IconButton
                        coroutines.launch {
                            sending = true
                            error = null
                            try {
                                val thread = scope.client.engagement.replyToChat(message.id, body)
                                close()
                                Agent44.open(scope.context, Route.Conversation(thread.conversation.id))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = scope.describe(e)
                            } finally {
                                sending = false
                            }
                        }
                    }, colors = IconButtonDefaults.iconButtonColors(containerColor = palette.strong)) {
                        GlyphIcon(Glyphs.send, 20.dp, palette.onStrong, scope.strings.get(R.string.a44_send))
                    }
                }
            }
        }
    }
}

/**
 * A banner at the top of the app's window: tap runs its action; the cross, or a swipe
 * sideways or up, dismisses it (when it can be dismissed).
 */
@Composable
internal fun Banner(message: InAppMessage, onEvent: (InAppMessageEvent) -> Unit, close: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val dy = remember { Animatable(0f) }
    var bannerSize by remember { mutableStateOf(IntSize.Zero) }
    var gone by remember { mutableStateOf(false) }
    val dismissLabel = scope.strings.get(R.string.a44_dismiss)
    fun dismiss() {
        if (gone) return
        gone = true
        onEvent(InAppMessageEvent.DISMISSED)
        close()
    }
    val swipe = if (!message.dismissible) Modifier else Modifier.pointerInput(Unit) {
        detectDragGestures(
            onDragEnd = {
                // Far enough (a third of its width sideways, half its height up) and it goes; else it springs back.
                val away = abs(dx.value) > bannerSize.width / 3f || dy.value < -bannerSize.height / 2f
                coroutines.launch {
                    if (away) {
                        if (abs(dx.value) > bannerSize.width / 3f) dx.animateTo(sign(dx.value) * bannerSize.width * 1.2f, tween(160))
                        else dy.animateTo(-bannerSize.height * 2f, tween(160))
                        dismiss()
                    } else {
                        launch { dx.animateTo(0f, spring()) }
                        dy.animateTo(0f, spring())
                    }
                }
            },
            onDragCancel = { coroutines.launch { launch { dx.animateTo(0f) }; dy.animateTo(0f) } },
        ) { change, drag ->
            change.consume()
            coroutines.launch {
                dx.snapTo(dx.value + drag.x)
                // Up only: down has nowhere to go.
                dy.snapTo((dy.value + drag.y).coerceAtMost(0f))
            }
        }
    }
    Surface(
        Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth()
            .onSizeChanged { bannerSize = it }
            .graphicsLayer {
                translationX = dx.value
                translationY = dy.value
                alpha = 1f - (abs(dx.value) / (bannerSize.width.coerceAtLeast(1) * 1.2f)).coerceIn(0f, 0.8f)
            }
            .then(swipe)
            .clickable {
                onEvent(InAppMessageEvent.CLICKED)
                if (runPrimaryAction(scope, message)) close()
            }.semantics {
                paneTitle = message.title
                if (message.dismissible) customActions = listOf(CustomAccessibilityAction(dismissLabel) { dismiss(); true })
            },
        shape = RoundedCornerShape(16.dp), color = palette.card, border = BorderStroke(1.dp, palette.border), shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            message.imageUrl?.let { RemoteImage(message.media.resolve(it, 256) ?: it, null, Modifier.size(40.dp), ContentScale.Crop, 160); Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                if (message.title.isNotBlank()) Text(message.title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                if (message.body.isNotBlank()) Text(message.body, color = palette.muted, fontSize = 14.sp, maxLines = 3)
            }
            if (message.dismissible) {
                IconButton(onClick = ::dismiss) { GlyphIcon(Glyphs.close, 18.dp, palette.muted, scope.strings.get(R.string.a44_close)) }
            }
        }
    }
}
