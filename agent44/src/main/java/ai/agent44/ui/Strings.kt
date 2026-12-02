package ai.agent44.ui

import android.content.Context
import ai.agent44.R
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The SDK's text, from `res/values/strings.xml` (names `a44_*`). Define strings with the
 * same names in your app to reword or translate them.
 */
class Agent44Strings internal constructor(private val context: Context) {
    fun get(id: Int): String = context.getString(id)
    fun get(id: Int, vararg args: Any): String = context.getString(id, *args)
    fun plural(id: Int, n: Int): String = context.resources.getQuantityString(id, n, n)

    fun conversationWith(name: String): String = if (name.isBlank()) get(R.string.a44_support) else get(R.string.a44_conversation_with, name.trim())
    fun articleCount(n: Int) = plural(R.plurals.a44_article_count, n)
    fun unreadConversations(n: Int) = plural(R.plurals.a44_unread_conversations, n)

    fun changelogLabel(label: String): String = when (label) {
        "new" -> get(R.string.a44_label_new)
        "improved" -> get(R.string.a44_label_improved)
        "fixed" -> get(R.string.a44_label_fixed)
        else -> label
    }

    /** "now", "5m", "3h", then a short date: like the conversation lists. */
    fun shortAgo(date: Date, now: Date = Date()): String {
        val seconds = (now.time - date.time) / 1000
        val today = Calendar.getInstance().apply { time = now }
        val then = Calendar.getInstance().apply { time = date }
        return when {
            seconds < 60 -> get(R.string.a44_just_now)
            seconds < 3600 -> get(R.string.a44_minutes_ago, (seconds / 60).toInt())
            sameDay(today, then) -> get(R.string.a44_hours_ago, (seconds / 3600).toInt())
            else -> shortDate(date, now)
        }
    }

    /** "12 Mar", or "12 Mar 2024" in another year, in the device's language. */
    fun shortDate(date: Date, now: Date = Date()): String {
        val then = Calendar.getInstance().apply { time = date }
        val year = Calendar.getInstance().apply { time = now }.get(Calendar.YEAR)
        val pattern = if (then.get(Calendar.YEAR) == year) "d MMM" else "d MMM yyyy"
        val skeleton = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), pattern)
        return java.text.SimpleDateFormat(skeleton, Locale.getDefault()).format(date)
    }

    /** "Today", "Yesterday", or a date: the thread's day separators. */
    fun dayLabel(date: Date, now: Date = Date()): String {
        val today = Calendar.getInstance().apply { time = now }
        val then = Calendar.getInstance().apply { time = date }
        val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return when {
            sameDay(today, then) -> get(R.string.a44_today)
            sameDay(yesterday, then) -> get(R.string.a44_yesterday)
            else -> shortDate(date, now)
        }
    }

    fun time(date: Date): String = android.text.format.DateFormat.getTimeFormat(context).format(date)

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
