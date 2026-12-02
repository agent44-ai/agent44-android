package ai.agent44.model

/** Something that happened in the SDK, from `Agent44.events`. */
sealed class Agent44Event

/** The SDK reached agent44 for this session: after the launch ping, `identify` or `logout`. */
data class SessionLoaded(val sessionId: String, val userId: String?) : Agent44Event()

/** A chat screen opened. [conversationId] is null for a new conversation. */
data class ChatOpened(val conversationId: String?) : Agent44Event()

/** A chat screen closed. */
data class ChatClosed(val conversationId: String?) : Agent44Event()

/** The user sent a message (agent44 has it). */
data class MessageSent(val conversationId: String, val message: Message) : Agent44Event()

/** A reply from the team or the AI agent arrived while a chat was open. */
data class MessageReceived(val conversationId: String, val message: Message) : Agent44Event()

/** An agent44 notification arrived while the app was open (`Agent44.handleForegroundPush`). */
data class PushReceived(val data: Map<String, String>) : Agent44Event()

/** The user chose an answer in a picker. */
data class PickerAnswered(val pickerId: String, val value: String, val label: String) : Agent44Event()

/** The user answered a field. */
data class FieldSubmitted(val fieldId: String, val value: String) : Agent44Event()
