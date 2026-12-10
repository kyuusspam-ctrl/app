package com.kyu.widgetstudio.core.model

/** Versions this host understands. Packages declaring anything newer are rejected with a clear message. */
object HostInfo {
    const val VERSION = "0.2.0"
    const val FORMAT_VERSION = 1
    const val SCHEMA_VERSION = 1
}

/** One problem found while validating a package, with a JSON-ish path such as `layout.children[1].style.fontSize`. */
data class ValidationIssue(val path: String, val message: String) {
    override fun toString(): String = "$path: $message"
}

/** Thrown for any untrusted-input problem. Safe to show to the user. */
class PackageFormatException(val issues: List<ValidationIssue>) :
    Exception(buildMessage(issues)) {
    constructor(message: String) : this(listOf(ValidationIssue("package", message)))

    companion object {
        private fun buildMessage(issues: List<ValidationIssue>): String {
            val shown = issues.take(4).joinToString("; ")
            val extra = issues.size - 4
            return if (extra > 0) "$shown (+$extra more)" else shown
        }
    }
}

data class WidgetManifest(
    val formatVersion: Int,
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val entry: String,
    val minHostVersion: String,
    val permissions: List<String>
)

enum class NodeType(val jsonName: String) {
    COLUMN("column"), ROW("row"), BOX("box"), TEXT("text"), IMAGE("image"), SPACER("spacer");

    companion object {
        fun fromJson(name: String): NodeType? = values().firstOrNull { it.jsonName == name }
        val jsonNames: String get() = values().joinToString(", ") { it.jsonName }
    }
}

/** Optional per-node visibility constraints, evaluated against the live widget size (dp). */
data class ShowWhen(
    val minWidthDp: Float? = null,
    val minHeightDp: Float? = null,
    val maxWidthDp: Float? = null,
    val maxHeightDp: Float? = null
) {
    fun matches(widthDp: Float, heightDp: Float): Boolean =
        (minWidthDp == null || widthDp >= minWidthDp) &&
            (minHeightDp == null || heightDp >= minHeightDp) &&
            (maxWidthDp == null || widthDp <= maxWidthDp) &&
            (maxHeightDp == null || heightDp <= maxHeightDp)
}

/** Parsed (and fully validated) widget.json component tree. Styles are still raw strings; see StyleEngine. */
sealed class WidgetNode {
    abstract val type: NodeType
    abstract val style: Map<String, String>
    abstract val showWhen: ShowWhen?
}

data class ColumnNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?,
    val children: List<WidgetNode>
) : WidgetNode() { override val type get() = NodeType.COLUMN }

data class RowNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?,
    val children: List<WidgetNode>
) : WidgetNode() { override val type get() = NodeType.ROW }

data class BoxNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?,
    val children: List<WidgetNode>
) : WidgetNode() { override val type get() = NodeType.BOX }

data class TextNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?,
    val text: String
) : WidgetNode() { override val type get() = NodeType.TEXT }

data class ImageNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?,
    val src: String,
    val contentDescription: String?
) : WidgetNode() { override val type get() = NodeType.IMAGE }

data class SpacerNode(
    override val style: Map<String, String>,
    override val showWhen: ShowWhen?
) : WidgetNode() { override val type get() = NodeType.SPACER }

data class WidgetDocument(
    val schemaVersion: Int,
    val minWidthDp: Int,
    val minHeightDp: Int,
    /** Author-supplied top-level style tokens merged over StyleEngine.DEFAULT_TOKENS. */
    val tokens: Map<String, String>,
    val root: WidgetNode
)
