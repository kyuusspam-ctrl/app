package com.kyu.widgetstudio.core.parser

import com.kyu.widgetstudio.core.model.*
import com.kyu.widgetstudio.core.style.StyleEngine
import com.kyu.widgetstudio.core.style.StyleException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Strict widget.json parser. Works on the untyped JSON tree (not reflection-based decoding) so that
 * every problem can be reported with a precise path, unknown keys/components are rejected, and
 * no component name is ever interpreted as a class or method name.
 */
object WidgetParser {
    const val MAX_DEPTH = 12
    const val MAX_NODES = 200
    const val MAX_TEXT_LENGTH = 500
    const val MAX_DISTINCT_IMAGES = 8
    private const val MAX_ISSUES = 25

    private val TOP_KEYS = setOf("schemaVersion", "size", "style", "layout", "logic")
    private val BASE_NODE_KEYS = setOf("type", "style", "showWhen")
    private val SHOW_WHEN_KEYS = setOf("minWidth", "minHeight", "maxWidth", "maxHeight")

    /** Image sources are flat files in assets/images or assets/icons with a raster extension. */
    val IMAGE_SRC = Regex("assets/(images|icons)/[A-Za-z0-9._-]{1,100}\\.(png|jpg|jpeg|webp)")

    private class Ctx {
        val issues = mutableListOf<ValidationIssue>()
        var nodeCount = 0
        val images = linkedSetOf<String>()
        var tokens: Map<String, String> = StyleEngine.DEFAULT_TOKENS
        fun error(path: String, message: String) {
            if (issues.size < MAX_ISSUES) issues += ValidationIssue(path, message)
        }
    }

    fun parse(jsonText: String): WidgetDocument {
        val element = try {
            Json.parseToJsonElement(jsonText)
        } catch (e: Exception) {
            val detail = e.message?.lineSequence()?.firstOrNull()?.take(160) ?: "syntax error"
            throw PackageFormatException(listOf(ValidationIssue("widget.json", "Invalid JSON: $detail")))
        }
        val ctx = Ctx()
        val doc = parseDocument(element, ctx)
        if (ctx.issues.isNotEmpty() || doc == null) throw PackageFormatException(ctx.issues.toList())
        return doc
    }

    private fun parseDocument(element: JsonElement, ctx: Ctx): WidgetDocument? {
        val root = element as? JsonObject
        if (root == null) {
            ctx.error("widget.json", "Top level must be a JSON object")
            return null
        }
        checkKeys(root, TOP_KEYS, "widget.json", ctx)

        val version = intOf(root["schemaVersion"])
        when {
            version == null -> ctx.error("schemaVersion", "Required integer")
            version > HostInfo.SCHEMA_VERSION ->
                ctx.error("schemaVersion", "Needs a newer Widget Studio (schema $version, this app supports ${HostInfo.SCHEMA_VERSION})")
            version < 1 -> ctx.error("schemaVersion", "Must be 1 or greater")
        }

        var minW = 0
        var minH = 0
        val size = root["size"]
        if (size !is JsonObject) {
            ctx.error("size", "Required object with minWidth and minHeight")
        } else {
            checkKeys(size, setOf("minWidth", "minHeight"), "size", ctx)
            minW = intInRange(size["minWidth"], "size.minWidth", 40, 1000, ctx) ?: 0
            minH = intInRange(size["minHeight"], "size.minHeight", 40, 1000, ctx) ?: 0
        }

        val styleElement = root["style"]
        if (styleElement != null) {
            val authorTokens = styleMap(styleElement, "style", ctx)
            try {
                ctx.tokens = StyleEngine.mergeTokens(authorTokens)
            } catch (e: StyleException) {
                ctx.error("style.${e.key ?: "?"}", e.message ?: "Invalid token")
            }
        }

        val logic = root["logic"]
        if (logic != null && !(logic is JsonObject && logic.isEmpty())) {
            ctx.error("logic", "Reserved in schema 1 and must be an empty object; scripts live in logic/main.js and are not executed yet")
        }

        val layout = root["layout"]
        val node = if (layout == null) {
            ctx.error("layout", "Required component object")
            null
        } else {
            parseNode(layout, "layout", 1, isRoot = true, ctx)
        }
        if (ctx.images.size > MAX_DISTINCT_IMAGES) {
            ctx.error("layout", "Uses ${ctx.images.size} different images; the limit is $MAX_DISTINCT_IMAGES")
        }
        if (node == null || ctx.issues.isNotEmpty()) return null
        return WidgetDocument(version ?: 1, minW, minH, ctx.tokens, node)
    }

    private fun parseNode(element: JsonElement, path: String, depth: Int, isRoot: Boolean, ctx: Ctx): WidgetNode? {
        if (++ctx.nodeCount > MAX_NODES) {
            if (ctx.nodeCount == MAX_NODES + 1) ctx.error(path, "Too many components (limit $MAX_NODES)")
            return null
        }
        if (depth > MAX_DEPTH) {
            ctx.error(path, "Nested deeper than $MAX_DEPTH levels")
            return null
        }
        val obj = element as? JsonObject
        if (obj == null) {
            ctx.error(path, "Component must be an object")
            return null
        }
        val typeName = stringOf(obj["type"])
        if (typeName == null) {
            ctx.error("$path.type", "Required string. Supported: ${NodeType.jsonNames}")
            return null
        }
        val type = NodeType.fromJson(typeName)
        if (type == null) {
            ctx.error("$path.type", "Unknown component '${typeName.take(40)}'. Supported: ${NodeType.jsonNames}")
            return null
        }

        if (obj.containsKey("action")) {
            ctx.error("$path.action", "Actions are not supported in schema 1")
        }
        val allowed = BASE_NODE_KEYS + when (type) {
            NodeType.COLUMN, NodeType.ROW, NodeType.BOX -> setOf("children")
            NodeType.TEXT -> setOf("text")
            NodeType.IMAGE -> setOf("src", "contentDescription")
            NodeType.SPACER -> emptySet()
        }
        checkKeys(obj, allowed, path, ctx, ignore = setOf("action")) // "action" gets its own message above

        val style = obj["style"]?.let { styleMap(it, "$path.style", ctx) } ?: emptyMap()
        val allowedStyle = StyleEngine.allowedKeys(type)
        for (key in style.keys) {
            if (key !in allowedStyle) {
                ctx.error("$path.style.$key", "Not a valid style for ${type.jsonName}. Allowed: ${allowedStyle.sorted().joinToString(", ")}")
            }
        }
        try {
            StyleEngine.validate(type, style.filterKeys { it in allowedStyle }, ctx.tokens)
        } catch (e: StyleException) {
            ctx.error("$path.style.${e.key ?: "?"}", e.message ?: "Invalid style")
        }

        val showWhen = obj["showWhen"]?.let { parseShowWhen(it, "$path.showWhen", ctx) }
        if (isRoot && obj.containsKey("showWhen")) {
            ctx.error("$path.showWhen", "The root component is always visible")
        }

        return when (type) {
            NodeType.COLUMN -> ColumnNode(style, showWhen, parseChildren(obj, path, depth, ctx))
            NodeType.ROW -> RowNode(style, showWhen, parseChildren(obj, path, depth, ctx))
            NodeType.BOX -> BoxNode(style, showWhen, parseChildren(obj, path, depth, ctx))
            NodeType.TEXT -> {
                val text = stringOf(obj["text"])
                if (text == null) {
                    ctx.error("$path.text", "Required string")
                    null
                } else if (text.length > MAX_TEXT_LENGTH) {
                    ctx.error("$path.text", "Longer than $MAX_TEXT_LENGTH characters")
                    null
                } else TextNode(style, showWhen, text)
            }
            NodeType.IMAGE -> {
                val src = stringOf(obj["src"])
                val description = obj["contentDescription"]?.let { stringOf(it) }
                if (obj.containsKey("contentDescription") && description == null) {
                    ctx.error("$path.contentDescription", "Must be a string")
                }
                if (src == null) {
                    ctx.error("$path.src", "Required string")
                    null
                } else if (!IMAGE_SRC.matches(src)) {
                    ctx.error("$path.src", "Must look like assets/images/name.png (png, jpg or webp, no subfolders, no URLs)")
                    null
                } else {
                    ctx.images += src
                    ImageNode(style, showWhen, src, description?.take(MAX_TEXT_LENGTH))
                }
            }
            NodeType.SPACER -> SpacerNode(style, showWhen)
        }
    }

    private fun parseChildren(obj: JsonObject, path: String, depth: Int, ctx: Ctx): List<WidgetNode> {
        val children = obj["children"] ?: return emptyList()
        if (children !is JsonArray) {
            ctx.error("$path.children", "Must be an array")
            return emptyList()
        }
        return children.mapIndexedNotNull { index, child ->
            parseNode(child, "$path.children[$index]", depth + 1, isRoot = false, ctx)
        }
    }

    private fun parseShowWhen(element: JsonElement, path: String, ctx: Ctx): ShowWhen? {
        val obj = element as? JsonObject
        if (obj == null) {
            ctx.error(path, "Must be an object")
            return null
        }
        checkKeys(obj, SHOW_WHEN_KEYS, path, ctx)
        fun limit(key: String): Float? {
            val value = obj[key] ?: return null
            val number = scalar(value)?.toFloatOrNull()
            if (number == null || number.isNaN() || number.isInfinite() || number < 0f || number > 4000f) {
                ctx.error("$path.$key", "Must be a number between 0 and 4000 (dp)")
                return null
            }
            return number
        }
        return ShowWhen(limit("minWidth"), limit("minHeight"), limit("maxWidth"), limit("maxHeight"))
    }

    // ---- helpers ----------------------------------------------------------------------------

    private fun checkKeys(obj: JsonObject, allowed: Set<String>, path: String, ctx: Ctx, ignore: Set<String> = emptySet()) {
        for (key in obj.keys) {
            if (key !in allowed && key !in ignore) {
                ctx.error("$path.$key", "Unknown key. Allowed: ${allowed.sorted().joinToString(", ")}")
            }
        }
    }

    /** String, number and boolean values are all accepted for style entries and normalised to text. */
    private fun scalar(element: JsonElement?): String? = when (element) {
        null -> null
        is JsonNull -> null
        is JsonPrimitive -> element.content
        else -> null
    }

    private fun stringOf(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content

    private fun intOf(element: JsonElement?): Int? =
        (element as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toIntOrNull()

    private fun intInRange(element: JsonElement?, path: String, min: Int, max: Int, ctx: Ctx): Int? {
        val value = intOf(element)
        if (value == null) {
            ctx.error(path, "Required integer")
            return null
        }
        if (value < min || value > max) {
            ctx.error(path, "Must be between $min and $max (dp)")
            return null
        }
        return value
    }

    private fun styleMap(element: JsonElement, path: String, ctx: Ctx): Map<String, String> {
        val obj = element as? JsonObject
        if (obj == null) {
            ctx.error(path, "Must be an object")
            return emptyMap()
        }
        val result = LinkedHashMap<String, String>()
        for ((key, value) in obj) {
            val text = scalar(value)
            if (text == null) ctx.error("$path.$key", "Must be a string, number or boolean") else result[key] = text
        }
        return result
    }
}
