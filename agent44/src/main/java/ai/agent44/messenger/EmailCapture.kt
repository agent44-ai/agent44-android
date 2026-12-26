package ai.agent44.messenger

import ai.agent44.model.Conversation
import ai.agent44.model.SavedEmail

/**
 * What the chat remembers about its "Get the reply by email" card until the app restarts:
 * the address saved in each conversation, and the conversations where the user said
 * "No thanks". Main thread only, like the rest of the SDK's state.
 */
internal object EmailCapture {
    private val saved = mutableMapOf<String, SavedEmail>()
    private val dismissed = mutableSetOf<String>()

    /** The address saved in this conversation since the app started, if any. */
    fun saved(conversationId: String): SavedEmail? = saved[conversationId]

    /** Remembers an address saved in [conversationId], so the card shows where replies go. */
    fun remember(conversationId: String, email: SavedEmail) {
        saved[conversationId] = email
    }

    /** "No thanks": hides the card in [conversationId] until the app restarts. */
    fun dismiss(conversationId: String) {
        dismissed += conversationId
    }

    /**
     * Whether the chat draws the card for [conversation]: open, and agent44 asks for an address
     * the user hasn't turned down, or one was saved here (shown as where replies go).
     */
    fun showsCard(conversation: Conversation?): Boolean {
        if (conversation == null || conversation.isClosed) return false
        if (saved.containsKey(conversation.id)) return true
        return conversation.askEmail && conversation.id !in dismissed
    }

    /** A rough check before sending: agent44 decides, and answers 422 for an address it won't take. */
    fun looksLikeEmail(value: String): Boolean = EMAIL.matches(value.trim())

    private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    /** Forgets everything (tests). */
    fun reset() {
        saved.clear()
        dismissed.clear()
    }
}
