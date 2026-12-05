package ai.agent44.ui.messenger

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import ai.agent44.R
import ai.agent44.api.ConversationsApi
import ai.agent44.messenger.OutgoingAttachment
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.pressScale
import ai.agent44.ui.LocalScope
import ai.agent44.ui.localBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A file being attached: uploading, uploaded ([uploaded]), or failed. */
private data class Staged(val key: Long, val name: String, val type: String, val bytes: ByteArray?, val uploaded: OutgoingAttachment? = null)

/**
 * The message box: buttons to attach a photo or a file (uploaded as soon as they're
 * picked), the text, and "Send". Send hands the message to the outbox and empties the box.
 */
@Composable
internal fun Composer(initialMessage: String?, onSend: (String, List<OutgoingAttachment>) -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val context = LocalContext.current
    val coroutines = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(initialMessage.orEmpty()) }
    val staged = remember { mutableStateListOf<Staged>() }
    var notice by remember { mutableStateOf<String?>(null) }
    var seq by remember { mutableStateOf(0L) }

    fun add(uri: Uri?) {
        uri ?: return
        if (staged.size >= ConversationsApi.MAX_ATTACHMENTS) {
            notice = scope.strings.get(R.string.a44_attachment_limit)
            return
        }
        coroutines.launch {
            notice = null
            val file = try {
                readFile(context, uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (file == null) {
                notice = scope.strings.get(R.string.a44_attachment_pick_failed)
                return@launch
            }
            val type = file.type?.takeIf { it in ConversationsApi.ALLOWED_TYPES } ?: ConversationsApi.contentTypeFor(file.name)
            if (type == null) {
                notice = scope.strings.get(R.string.a44_attachment_unsupported)
                return@launch
            }
            if (file.bytes.size > ConversationsApi.MAX_ATTACHMENT_BYTES) {
                notice = scope.strings.get(R.string.a44_attachment_too_large)
                return@launch
            }
            val item = Staged(seq++, file.name, type, file.bytes)
            staged.add(item)
            try {
                val uploaded = scope.client.conversations.upload(file.bytes, file.name, type)
                val i = staged.indexOfFirst { it.key == item.key }
                if (i >= 0) {
                    staged[i] = item.copy(
                        uploaded = OutgoingAttachment(uploaded.id, uploaded.name, uploaded.type, uploaded.size, if (type.startsWith("image/")) file.bytes else null),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                staged.removeAll { it.key == item.key }
                notice = scope.describe(e)
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { add(it) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { add(it) }
    val uploading = staged.any { it.uploaded == null }
    val canSend = !uploading && (text.isNotBlank() || staged.isNotEmpty())

    fun send() {
        if (!canSend) return
        onSend(text.trim(), staged.mapNotNull { it.uploaded })
        text = ""
        staged.clear()
        notice = null
    }

    // Like the Flutter SDK's: a card with the text on top, and under it the attach buttons
    // and a "Send" button with its label and a paper plane.
    ContentColumn {
        Surface(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.border),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
                notice?.let {
                    Text(it, color = palette.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (staged.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (item in staged) StagedChip(item) { staged.removeAll { it.key == item.key } }
                    }
                }
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp, max = 160.dp),
                    placeholder = { Text(scope.strings.get(R.string.a44_composer_hint), color = palette.muted) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = palette.brand, focusedTextColor = palette.text, unfocusedTextColor = palette.text,
                    ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { filePicker.launch("*/*") }, modifier = Modifier.size(44.dp)) {
                        GlyphIcon(Glyphs.attach, 22.dp, palette.muted, scope.strings.get(R.string.a44_attach))
                    }
                    Spacer(Modifier.width(2.dp))
                    IconButton(
                        onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.size(44.dp),
                    ) { GlyphIcon(Glyphs.image, 22.dp, palette.muted, scope.strings.get(R.string.a44_attach_photo_tooltip)) }
                    Spacer(Modifier.weight(1f))
                    // Presses to 0.94 and springs back (M11); Material fades its colours as text arrives.
                    val sendInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = ::send,
                        enabled = canSend,
                        interactionSource = sendInteraction,
                        modifier = Modifier.pressScale(sendInteraction).defaultMinSize(minHeight = 44.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.strong, contentColor = palette.onStrong,
                            disabledContainerColor = palette.chip, disabledContentColor = palette.muted,
                        ),
                    ) {
                        Text(scope.strings.get(R.string.a44_send), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.width(8.dp))
                        GlyphIcon(Glyphs.send, 16.dp, if (canSend) palette.onStrong else palette.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun StagedChip(item: Staged, onRemove: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Surface(shape = RoundedCornerShape(12.dp), color = palette.page, border = BorderStroke(1.dp, palette.border)) {
        Row(Modifier.padding(start = 6.dp, top = 0.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            val bitmap = remember(item.key) { if (item.type.startsWith("image/")) localBitmap(item.bytes, 120) else null }
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(palette.chip), contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap, null, Modifier.size(36.dp), contentScale = ContentScale.Crop) else GlyphIcon(Glyphs.document, 18.dp, palette.muted)
                if (item.uploaded == null) CircularProgressIndicator(Modifier.size(18.dp), color = palette.brand, strokeWidth = 2.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(item.name, color = palette.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp))
            // A 48dp touch target that looks as small as before: the cross on a 28dp circle.
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(palette.chip), contentAlignment = Alignment.Center) {
                    GlyphIcon(Glyphs.close, 16.dp, palette.muted, scope.strings.get(R.string.a44_remove_attachment, item.name))
                }
            }
        }
    }
}

private class PickedFile(val name: String, val type: String?, val bytes: ByteArray)

/** Reads a picked file (never more than the upload limit plus one byte). */
private suspend fun readFile(context: Context, uri: Uri): PickedFile? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    var name = "file"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0)?.let { name = it }
    }
    val type = resolver.getType(uri)
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > ConversationsApi.MAX_ATTACHMENT_BYTES) {
                out.write(buffer, 0, n)
                break
            }
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    } ?: return@withContext null
    PickedFile(name, type, bytes)
}

