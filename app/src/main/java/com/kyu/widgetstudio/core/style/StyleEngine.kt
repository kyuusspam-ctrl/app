package com.kyu.widgetstudio.core.style

import com.kyu.widgetstudio.core.model.NodeType

/** A single invalid style value. [key] is the style key (or token name) at fault. */
class StyleException(val key: String?, message: String) : Exception(message)

sealed interface Dim {
    data object Wrap : Dim
    data object Fill : Dim
    data class Fixed(val dp: Float) : Dim
}

data class Insets(val start: Float = 0f, val top: Float = 0f, val end: Float = 0f, val bottom: Float = 0f)

enum class HAlign { START, CENTER, END }
enum class VAlign { TOP, CENTER, BOTTOM }
enum class FontWeightSpec { NORMAL, MEDIUM, BOLD }
enum class ImageScaleSpec { FIT, CROP, FILL }

/** Style that applies to every component's outer box. */
data class BoxStyle(
    val width: Dim = Dim.Wrap,
    val height: Dim = Dim.Wrap,
    val grow: Boolean = false,
    val padding: Insets = Insets(),
    val backgroundArgb: Int? = null,
    val cornerRadiusDp: Float = 0f
)

data class ContainerStyle(
    val hAlign: HAlign = HAlign.START,
    val vAlign: VAlign = VAlign.TOP,
    val spacingDp: Float = 0f
)

data class TextSpec(
    val colorArgb: Int,
    val fontSizeSp: Float,
    val weight: FontWeightSpec,
    val align: HAlign,
    val maxLines: Int
)

/**
 * Resolves CSS-like style maps into typed values. This is the single source of truth for what a
 * valid style is: the parser dry-runs it for validation, the layout engine runs it for rendering.
 */
object StyleEngine {
    private const val TOKEN_PREFIX = '$'

    val DEFAULT_TOKENS: Map<String, String> = mapOf(
        "background" to "#1B1B1F",
        "foreground" to "#E3E2E6",
        "accent" to "#A8C7FA",
        "cornerRadius" to "24"
    )

    private val TOKEN_NAME = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")
    private val COLOR = Regex("#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})")

    private val COMMON = setOf(
        "width", "height", "grow",
        "padding", "paddingHorizontal", "paddingVertical",
        "paddingStart", "paddingTop", "paddingEnd", "paddingBottom",
        "background", "cornerRadius"
    )
    private val ALIGN = setOf("alignHorizontal", "alignVertical")

    fun allowedKeys(type: NodeType): Set<String> = when (type) {
        NodeType.COLUMN, NodeType.ROW -> COMMON + ALIGN + "spacing"
        NodeType.BOX -> COMMON + ALIGN
        NodeType.TEXT -> COMMON + setOf("color", "fontSize", "weight", "textAlign", "maxLines")
        NodeType.IMAGE -> COMMON + "scale"
        NodeType.SPACER -> setOf("width", "height", "grow")
    }

    /** Validates author tokens and merges them over the defaults. */
    fun mergeTokens(author: Map<String, String>): Map<String, String> {
        for ((name, value) in author) {
            if (!TOKEN_NAME.matches(name)) throw StyleException(name, "Invalid token name '$name'")
            if (value.trim().startsWith(TOKEN_PREFIX)) {
                throw StyleException(name, "Token '$name' cannot reference another token")
            }
        }
        val merged = DEFAULT_TOKENS + author
        for (colorKey in listOf("background", "foreground", "accent")) {
            parseColor(merged.getValue(colorKey).trim(), colorKey)
        }
        parseNumber(merged.getValue("cornerRadius").trim(), "cornerRadius", 0f, 64f)
        return merged
    }

    // ---- primitives -------------------------------------------------------------------------

    fun parseColor(value: String, key: String?): Int {
        if (value.equals("transparent", ignoreCase = true)) return 0
        val match = COLOR.matchEntire(value)
            ?: throw StyleException(key, "Invalid color '$value' (use #RRGGBB or #AARRGGBB)")
        val hex = match.groupValues[1]
        val argb = if (hex.length == 6) 0xFF000000L or hex.toLong(16) else hex.toLong(16)
        return argb.toInt()
    }

    fun parseNumber(value: String, key: String?, min: Float, max: Float): Float {
        val number = value.toFloatOrNull()
        if (number == null || number.isNaN() || number.isInfinite()) {
            throw StyleException(key, "'$value' is not a number")
        }
        if (number < min || number > max) {
            throw StyleException(key, "$key must be between ${fmt(min)} and ${fmt(max)} (got ${fmt(number)})")
        }
        return number
    }

    private fun fmt(f: Float): String = if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()

    private fun raw(style: Map<String, String>, key: String, tokens: Map<String, String>): String? {
        val value = style[key]?.trim() ?: return null
        if (value.startsWith(TOKEN_PREFIX)) {
            return tokens[value.substring(1)]?.trim()
                ?: throw StyleException(key, "Unknown theme token '$value'")
        }
        return value
    }

    private fun dp(style: Map<String, String>, key: String, tokens: Map<String, String>, min: Float, max: Float): Float? =
        raw(style, key, tokens)?.let { parseNumber(it, key, min, max) }

    private fun dim(style: Map<String, String>, key: String, tokens: Map<String, String>): Dim {
        val value = raw(style, key, tokens) ?: return Dim.Wrap
        return when (value) {
            "fill" -> Dim.Fill
            "wrap" -> Dim.Wrap
            else -> Dim.Fixed(parseNumber(value, key, 0f, 1024f))
        }
    }

    private fun bool(style: Map<String, String>, key: String, tokens: Map<String, String>): Boolean {
        return when (val value = raw(style, key, tokens)) {
            null, "false" -> false
            "true" -> true
            else -> throw StyleException(key, "$key must be true or false (got '$value')")
        }
    }

    private fun <T> choice(
        style: Map<String, String>, key: String, tokens: Map<String, String>,
        options: Map<String, T>, default: T
    ): T {
        val value = raw(style, key, tokens) ?: return default
        return options[value]
            ?: throw StyleException(key, "$key must be one of ${options.keys.joinToString(", ")} (got '$value')")
    }

    // ---- resolvers --------------------------------------------------------------------------

    fun resolveBox(style: Map<String, String>, tokens: Map<String, String>): BoxStyle {
        val all = dp(style, "padding", tokens, 0f, 128f)
        val horizontal = dp(style, "paddingHorizontal", tokens, 0f, 128f)
        val vertical = dp(style, "paddingVertical", tokens, 0f, 128f)
        val padding = Insets(
            start = dp(style, "paddingStart", tokens, 0f, 128f) ?: horizontal ?: all ?: 0f,
            top = dp(style, "paddingTop", tokens, 0f, 128f) ?: vertical ?: all ?: 0f,
            end = dp(style, "paddingEnd", tokens, 0f, 128f) ?: horizontal ?: all ?: 0f,
            bottom = dp(style, "paddingBottom", tokens, 0f, 128f) ?: vertical ?: all ?: 0f
        )
        return BoxStyle(
            width = dim(style, "width", tokens),
            height = dim(style, "height", tokens),
            grow = bool(style, "grow", tokens),
            padding = padding,
            backgroundArgb = raw(style, "background", tokens)?.let { parseColor(it, "background") },
            cornerRadiusDp = dp(style, "cornerRadius", tokens, 0f, 64f) ?: 0f
        )
    }

    private val H_OPTIONS = mapOf("start" to HAlign.START, "center" to HAlign.CENTER, "end" to HAlign.END)
    private val V_OPTIONS = mapOf("top" to VAlign.TOP, "center" to VAlign.CENTER, "bottom" to VAlign.BOTTOM)

    fun resolveContainer(style: Map<String, String>, tokens: Map<String, String>): ContainerStyle =
        ContainerStyle(
            hAlign = choice(style, "alignHorizontal", tokens, H_OPTIONS, HAlign.START),
            vAlign = choice(style, "alignVertical", tokens, V_OPTIONS, VAlign.TOP),
            spacingDp = dp(style, "spacing", tokens, 0f, 128f) ?: 0f
        )

    fun resolveText(style: Map<String, String>, tokens: Map<String, String>): TextSpec {
        val color = raw(style, "color", tokens) ?: tokens.getValue("foreground").trim()
        val weightRaw = raw(style, "weight", tokens)
        val weight = when {
            weightRaw == null || weightRaw == "normal" -> FontWeightSpec.NORMAL
            weightRaw == "medium" -> FontWeightSpec.MEDIUM
            weightRaw == "bold" -> FontWeightSpec.BOLD
            else -> {
                val numeric = parseNumber(weightRaw, "weight", 100f, 900f)
                when {
                    numeric <= 450f -> FontWeightSpec.NORMAL
                    numeric < 600f -> FontWeightSpec.MEDIUM
                    else -> FontWeightSpec.BOLD
                }
            }
        }
        val lines = raw(style, "maxLines", tokens)?.let { parseNumber(it, "maxLines", 1f, 20f).toInt() }
        return TextSpec(
            colorArgb = parseColor(color, "color"),
            fontSizeSp = dp(style, "fontSize", tokens, 6f, 120f) ?: 14f,
            weight = weight,
            align = choice(style, "textAlign", tokens, H_OPTIONS, HAlign.START),
            maxLines = lines ?: Int.MAX_VALUE
        )
    }

    fun resolveImageScale(style: Map<String, String>, tokens: Map<String, String>): ImageScaleSpec =
        choice(
            style, "scale", tokens,
            mapOf("fit" to ImageScaleSpec.FIT, "crop" to ImageScaleSpec.CROP, "fill" to ImageScaleSpec.FILL),
            ImageScaleSpec.FIT
        )

    /** Resolves everything a node of [type] may carry; used for eager validation at import time. */
    fun validate(type: NodeType, style: Map<String, String>, tokens: Map<String, String>) {
        resolveBox(style, tokens)
        when (type) {
            NodeType.COLUMN, NodeType.ROW, NodeType.BOX -> resolveContainer(style, tokens)
            NodeType.TEXT -> resolveText(style, tokens)
            NodeType.IMAGE -> resolveImageScale(style, tokens)
            NodeType.SPACER -> Unit
        }
    }
}
