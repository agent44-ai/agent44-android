package ai.agent44.messenger

import ai.agent44.api.ConversationsApi
import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Exception
import ai.agent44.core.integer
import ai.agent44.core.isoString
import ai.agent44.core.obj
import ai.agent44.core.parseIsoDate
import ai.agent44.core.sdkError
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.core.toJsonElement
import ai.agent44.model.ConversationThread
import ai.agent44.model.Message
import ai.agent44.model.StarterAnswer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList

/** Where a message the user sent stands until agent44 has it. */
enum class OutgoingStatus {
    /** On its way (or waiting its turn behind an earlier message). */
    SENDING,

    /** Not sent: see [OutgoingMessage.error]. It stays until it's tried again or deleted. */
    FAILED,
}

/** A file already uploaded for an [OutgoingMessage]. */
data class OutgoingAttachment(
    /** The upload's id. */
    val id: String,
    val name: String,
    val type: String,
    val size: Int,
    /** The picture itself, to show before the server's copy is fetched. In memory only. */
    val bytes: ByteArray? = null,
) {
    val isImage: Boolean get() = type.startsWith("image/")
    override fun equals(other: Any?) = other is OutgoingAttachment && other.id == id
    override fun hashCode() = id.hashCode()
}

/** A message the user sent that agent44 doesn't have yet ([MessageOutbox]). */
data class OutgoingMessage(
    /** Its id here, and the message's [Message.clientId] once it's sent. */
    val clientId: String,
    val body: String,
    val attachments: List<OutgoingAttachment> = emptyList(),
    /** When the user pressed Send, on this device's clock. */
    val createdAt: Date,
    val status: OutgoingStatus = OutgoingStatus.SENDING,
    /** Why it failed, usually an [Agent44Exception]. Null while sending and for one restored after a restart. */
    val error: Throwable? = null,
    /** The messenger's starter it answers, for a new chat's first message: agent44 opens the conversation from it. */
    val starter: StarterAnswer? = null,
) {
    val isFailed: Boolean get() = status == OutgoingStatus.FAILED

    /** Whether it failed with an [error] this run (false for one restored after a restart). */
    val hasError: Boolean get() = error != null

    /** Whether sending it again unchanged can work: no answer came, or the server broke (5xx). */
    val retryable: Boolean get() = MessageOutbox.isRetryable(error)

    internal fun with(status: OutgoingStatus, error: Throwable? = null) = copy(status = status, error = error)
}

/** A message went in ([MessageOutbox.addSentListener]). */
data class OutboxSent(
    /** The conversation's id. */
    val thread: String,
    /** The thread's name when the message was written: [thread], or a made-up one when this send opened it. */
    val from: String,
    val started: Boolean,
    val item: OutgoingMessage,
    /** The stored message. Null only when the conversation was opened and the answer left its messages out. */
    val message: Message?,
    /** The conversation as it was opened, when [started]. */
    val opened: ConversationThread? = null,
)

/**
 * The messages the user has sent that aren't in yet, like agent44-flutter's `MessageOutbox`:
 *
 * * **One at a time per thread, in the order written.** In a new chat the first message
 *   opens the conversation and the rest go into it.
 * * **Every message has a client id**, kept for every retry; agent44 stores a message once
 *   per id. The outbox only retries unasked once agent44 has said it does ([serverDedupes]).
 * * **A failure is kept, never dropped**, and unsent messages are saved on the device.
 * * **The server's copy wins**: [settle] drops the local one.
 *
 * Every method must be called on [scope]'s thread (the main thread in the SDK).
 */
class MessageOutbox(
    private val api: ConversationsApi,
    private val scope: CoroutineScope,
    private val read: (suspend (String) -> String?)? = null,
    private val write: (suspend (String, String?) -> Unit)? = null,
    /** How long to wait before each automatic retry of a message that got no answer. */
    val retryDelaysMillis: List<Long> = listOf(1_000, 3_000),
) {
    private val lists = LinkedHashMap<String, List<OutgoingMessage>>()
    private val aliases = HashMap<String, String>()
    private val running = HashSet<String>()
    private val held = HashSet<String>()
    private val sentListeners = CopyOnWriteArrayList<(OutboxSent) -> Unit>()
    private val _version = MutableStateFlow(0L)
    private var newSeq = 1
    private var saving: Job? = null
    private var closed = false
    private var dedupes = false

    /** Goes up after every change to any thread's messages. */
    val version: StateFlow<Long> get() = _version

    /**
     * Whether agent44 stores a message once per client id. While false, nothing is sent
     * again without the user asking. Turning true sends what was waiting for it.
     */
    var serverDedupes: Boolean
        get() = dedupes
        set(value) {
            if (dedupes == value) return
            dedupes = value
            if (value) retryFailed()
        }

    /** Called (synchronously) when a message went in, just before it leaves its thread's list. */
    fun addSentListener(listener: (OutboxSent) -> Unit): () -> Unit {
        sentListeners.add(listener)
        return { sentListeners.remove(listener) }
    }

    /** The name of a chat that has no conversation yet. */
    val newThread: String get() = "$NEW_PREFIX$newSeq"

    /** A thread's current name: the conversation's id once a made-up name's chat has one. */
    fun resolve(thread: String): String = aliases[thread] ?: thread

    /** The thread's unsent messages, oldest first. */
    fun items(thread: String): List<OutgoingMessage> = lists[resolve(thread)].orEmpty()

    /** Whether anything is unsent, in any thread. */
    val isEmpty: Boolean get() = lists.isEmpty()

    /** Queues a message and starts sending it. */
    fun add(thread: String, body: String, attachments: List<OutgoingAttachment> = emptyList(), starter: StarterAnswer? = null): OutgoingMessage {
        val key = resolve(thread)
        val item = OutgoingMessage(
            clientId = ConversationsApi.newClientId(), body = body, attachments = attachments.toList(), createdAt = Date(), starter = starter,
        )
        set(key, lists[key].orEmpty() + item)
        launchRun(key)
        return item
    }

    /** "Try again" on a failed message: the same message, under the same id. */
    fun retry(thread: String, clientId: String) {
        val key = resolve(thread)
        val list = lists[key] ?: return
        if (list.none { it.clientId == clientId && it.isFailed }) return
        set(key, list.map { if (it.clientId == clientId) it.with(OutgoingStatus.SENDING) else it })
        launchRun(key)
    }

    /** Tries again every message that failed for a reason that may have passed, once [serverDedupes]. */
    fun retryFailed(thread: String? = null) {
        if (!dedupes) return
        val only = thread?.let(::resolve)
        for (key in lists.keys.toList()) {
            if (only != null && key != only) continue
            val list = lists[key] ?: continue
            if (list.none { it.isFailed && it.retryable }) continue
            set(key, list.map { if (it.isFailed && it.retryable) it.with(OutgoingStatus.SENDING) else it })
            launchRun(key)
        }
    }

    /** Deletes an unsent message. One whose request is already on its way may still arrive. */
    fun discard(thread: String, clientId: String) = remove(resolve(thread), setOf(clientId))

    /** agent44 has these messages (they came back in a poll): drops the local copies. */
    fun settle(thread: String, clientIds: Iterable<String>) = remove(resolve(thread), clientIds.toSet())

    /** Keeps [thread]'s messages waiting until [release]: for a chat that doesn't know yet which conversation it is. */
    fun hold(thread: String) {
        held.add(resolve(thread))
    }

    /** Lets [thread]'s messages go; with [into], the chat turned out to be that conversation. */
    fun release(thread: String, into: String? = null) {
        var key = resolve(thread)
        if (!held.remove(key)) return
        if (into != null && into != key) key = rename(key, into)
        launchRun(key)
    }

    /** Forgets every unsent message, on the device too: the user signed out. */
    suspend fun clear() {
        lists.clear()
        aliases.clear()
        held.clear()
        newSeq++
        notifyChanged()
        save()?.join()
    }

    /** Loads the messages a previous run left unsent, as failed. Never throws. */
    suspend fun restore() {
        val read = read ?: return
        try {
            val raw = read(STORAGE_KEY) ?: return
            val decoded = sdkJson.parseToJsonElement(raw) as? JsonObject ?: return
            if (integer(decoded["v"]) != 1) return
            val threads = obj(decoded["threads"]) ?: return
            for ((thread, list) in threads) {
                if (list !is JsonArray) continue
                val key = if (isNewThread(thread)) newThread else thread
                val items = list.mapNotNull(::fromJson)
                if (items.isNotEmpty()) lists[key] = lists[key].orEmpty() + items
            }
            if (lists.isNotEmpty()) notifyChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.STORAGE, e, "agent44: reading unsent messages failed: $e")
        }
    }

    fun close() {
        closed = true
    }

    /** For tests: completes once everything so far is written. */
    suspend fun awaitSaved() {
        saving?.join()
    }

    // ---- Sending -------------------------------------------------------------------

    private fun launchRun(thread: String) {
        scope.launch { run(thread) }
    }

    /** Sends the thread's waiting messages one after another. One runner per thread. */
    private suspend fun run(thread: String) {
        var key = resolve(thread)
        if (key in running || key in held || closed) return
        running.add(key)
        try {
            while (!closed && key !in held) {
                val item = lists[key]?.firstOrNull { it.status == OutgoingStatus.SENDING } ?: return
                val outcome: Pair<Message?, ConversationThread?>?
                try {
                    outcome = deliver(key, item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val failed = lists[key].orEmpty().map { if (it.clientId == item.clientId) it.with(OutgoingStatus.FAILED, e) else it }
                    if (failed.isNotEmpty()) set(key, failed)
                    continue
                }
                // Dropped while it waited to be retried (deleted, or the server already had it).
                if (outcome == null) continue
                val from = key
                val opened = outcome.second
                val started = opened != null && opened.conversation.id != key
                if (started) {
                    running.remove(key)
                    key = rename(key, opened.conversation.id)
                    running.add(key)
                }
                // Listeners first, so whoever shows the thread has the stored message before the local one goes.
                val event = OutboxSent(key, from, started, item, outcome.first, opened)
                for (listener in sentListeners) listener(event)
                set(key, lists[key].orEmpty().filter { it.clientId != item.clientId })
            }
        } finally {
            running.remove(key)
        }
    }

    /** One message, tried again after each failure that got no answer. Null when it left the list meanwhile. */
    private suspend fun deliver(key: String, item: OutgoingMessage): Pair<Message?, ConversationThread?>? {
        var attempt = 0
        while (true) {
            try {
                val ids = item.attachments.map { it.id }
                if (isNewThread(key)) {
                    val opened = api.create(body = item.body, attachmentIds = ids, clientId = item.clientId, starter = item.starter)
                    val mine = opened.messages.lastOrNull { it.isFromUser } ?: opened.messages.lastOrNull()
                    return mine?.withClientId(item.clientId) to opened
                }
                val message = api.send(key, body = item.body, attachmentIds = ids, clientId = item.clientId)
                return message.withClientId(item.clientId) to null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!dedupes || attempt >= retryDelaysMillis.size || !isRetryable(e) || closed) throw e
                delay(retryDelaysMillis[attempt])
                attempt++
                val still = lists[key]?.any { it.clientId == item.clientId && it.status == OutgoingStatus.SENDING } ?: false
                if (!still) return null
            }
        }
    }

    /** The thread [from] becomes [to] (a conversation's id), and [from] leads there from now on. */
    private fun rename(from: String, to: String): String {
        val list = lists.remove(from)
        for (alias in aliases.keys.toList()) if (aliases[alias] == from) aliases[alias] = to
        aliases[from] = to
        if (held.remove(from)) held.add(to)
        if (from == newThread) newSeq++
        if (!list.isNullOrEmpty()) lists[to] = lists[to].orEmpty() + list
        notifyChanged()
        save()
        return to
    }

    private fun remove(key: String, clientIds: Set<String>) {
        val list = lists[key] ?: return
        if (clientIds.isEmpty() || list.none { it.clientId in clientIds }) return
        set(key, list.filter { it.clientId !in clientIds })
    }

    private fun set(key: String, list: List<OutgoingMessage>) {
        if (list.isEmpty()) lists.remove(key) else lists[key] = list
        notifyChanged()
        save()
    }

    private fun notifyChanged() {
        _version.value = _version.value + 1
    }

    // ---- On the device -------------------------------------------------------------

    /** Writes what's unsent, one write after another so an older one never lands last. */
    private fun save(): Job? {
        val write = write ?: return null
        val previous = saving
        val job = scope.launch {
            previous?.join()
            try {
                write(STORAGE_KEY, encode())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sdkError(Agent44ErrorContext.STORAGE, e, "agent44: saving unsent messages failed: $e")
            }
        }
        saving = job
        return job
    }

    private fun encode(): String? = if (lists.isEmpty()) null else toJsonElement(
        mapOf("v" to 1, "threads" to lists.mapValues { (_, v) -> v.map(::toJson) }),
    ).toString()

    companion object {
        /** Where unsent messages are kept on the device. */
        const val STORAGE_KEY = "outbox"
        private const val NEW_PREFIX = "new:"

        /** Whether [thread] names a chat with no conversation yet. */
        @JvmStatic
        fun isNewThread(thread: String): Boolean = thread.startsWith(NEW_PREFIX)

        /** Whether a send that failed with [error] can work if tried again as it is. */
        @JvmStatic
        fun isRetryable(error: Throwable?): Boolean = error !is Agent44Exception || error.isNetworkError || (error.statusCode ?: 0) >= 500

        private fun toJson(i: OutgoingMessage): Map<String, Any?> = buildMap {
            put("client_id", i.clientId)
            put("body", i.body)
            put("created_at", isoString(i.createdAt))
            if (i.attachments.isNotEmpty()) put("attachments", i.attachments.map { mapOf("id" to it.id, "name" to it.name, "type" to it.type, "size" to it.size) })
            if (i.starter != null) put("starter", i.starter.toJson())
        }

        private fun fromJson(value: JsonElement): OutgoingMessage? {
            val json = value as? JsonObject ?: return null
            val clientId = str(json["client_id"])?.ifEmpty { null } ?: return null
            val body = str(json["body"]) ?: return null
            return OutgoingMessage(
                clientId = clientId,
                body = body,
                createdAt = str(json["created_at"])?.let(::parseIsoDate) ?: Date(),
                status = OutgoingStatus.FAILED,
                attachments = (json["attachments"] as? JsonArray)?.mapNotNull { a ->
                    val o = a as? JsonObject ?: return@mapNotNull null
                    val id = str(o["id"]) ?: return@mapNotNull null
                    OutgoingAttachment(id, str(o["name"]) ?: "file", str(o["type"]) ?: "application/octet-stream", integer(o["size"]) ?: 0)
                }.orEmpty(),
                starter = obj(json["starter"])?.let(StarterAnswer::fromJson),
            )
        }
    }
}
