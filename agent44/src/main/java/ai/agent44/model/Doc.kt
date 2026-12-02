package ai.agent44.model

import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.core.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Rich content from agent44: help articles, changelog updates, posts and What's New.
 * ProseMirror (Tiptap) JSON limited to a fixed set of nodes and marks. Anything unknown is
 * kept as a [DocNode] and skipped by the SDK's renderer, so newer content never breaks it.
 */
data class Doc(val content: List<DocNode>) {
    val isEmpty: Boolean get() = content.isEmpty()

    /** All the text, for previews. */
    val plainText: String get() = content.map { it.plainText }.filter { it.isNotEmpty() }.joinToString("\n")

    companion object {
        @JvmField val EMPTY = Doc(emptyList())

        fun fromJson(json: JsonElement?): Doc {
            val map = obj(json) ?: return EMPTY
            return Doc(list(map["content"], DocNode::fromJson))
        }
    }
}

data class DocNode(
    /** `paragraph`, `heading`, `text`, `bulletList`, `image`, `callout`, `table`… */
    val type: String,
    val attrs: JsonObject = JsonObject(emptyMap()),
    val content: List<DocNode> = emptyList(),
    /** For `text` nodes. */
    val text: String? = null,
    val marks: List<DocMark> = emptyList(),
) {
    fun attr(key: String): String? = str(attrs[key])
    fun intAttr(key: String): Int? = integer(attrs[key])

    val plainText: String
        get() = when (type) {
            "text" -> text.orEmpty()
            "hardBreak" -> "\n"
            else -> content.joinToString(if (type in setOf("paragraph", "heading", "codeBlock")) "" else "\n") { it.plainText }
        }

    companion object {
        fun fromJson(json: JsonObject): DocNode? {
            val type = str(json["type"]) ?: return null
            return DocNode(type, obj(json["attrs"]) ?: JsonObject(emptyMap()), list(json["content"], ::fromJson), str(json["text"]), list(json["marks"], DocMark::fromJson))
        }
    }
}

data class DocMark(
    /** `bold`, `italic`, `underline`, `strike`, `code` or `link` (with `href`). */
    val type: String,
    val attrs: JsonObject = JsonObject(emptyMap()),
) {
    val href: String? get() = str(attrs["href"])

    companion object {
        fun fromJson(json: JsonObject) = str(json["type"])?.let { DocMark(it, obj(json["attrs"]) ?: JsonObject(emptyMap())) }
    }
}

/**
 * Turns image `src` paths in a [Doc] into URLs: the path with `media_prefix` replaced by
 * `media_base`. Images can be resized with `?w=` (64, 128, 256, 512, 1024 or 2048).
 */
data class MediaResolver(val base: String? = null, val prefix: String? = null) {
    /** The URL for [src], sized to at least [widthPx] pixels. */
    fun resolve(src: String?, widthPx: Int? = null): String? {
        if (src.isNullOrEmpty()) return null
        val url = when {
            src.startsWith("https://") || src.startsWith("http://") -> src
            base != null && prefix != null && src.startsWith(prefix) -> base + src.substring(prefix.length)
            else -> return null
        }
        if (widthPx == null || base == null || !url.startsWith(base)) return url
        val w = WIDTHS.firstOrNull { it >= widthPx } ?: WIDTHS.last()
        return url + (if (url.contains('?')) "&" else "?") + "w=$w"
    }

    companion object {
        @JvmField val NONE = MediaResolver()
        val WIDTHS = listOf(64, 128, 256, 512, 1024, 2048)
        fun fromJson(json: JsonObject) = MediaResolver(str(json["media_base"]), str(json["media_prefix"]))
    }
}
