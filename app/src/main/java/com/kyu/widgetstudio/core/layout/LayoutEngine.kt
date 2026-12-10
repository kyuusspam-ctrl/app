package com.kyu.widgetstudio.core.layout

import com.kyu.widgetstudio.core.model.*
import com.kyu.widgetstudio.core.style.*

/**
 * Renderer-agnostic, fully resolved tree. The Glance renderer maps this 1:1 onto Glance
 * composables, so all decisions (token lookup, defaults, spacing, responsive visibility)
 * are made here and are unit-testable on a plain JVM.
 */
sealed interface RenderNode

enum class ContainerKind { COLUMN, ROW, BOX }

data class RenderContainer(
    val kind: ContainerKind,
    val box: BoxStyle,
    val hAlign: HAlign,
    val vAlign: VAlign,
    val children: List<RenderNode>
) : RenderNode

data class RenderText(val text: String, val box: BoxStyle, val spec: TextSpec) : RenderNode
data class RenderImage(val src: String, val contentDescription: String?, val box: BoxStyle, val scale: ImageScaleSpec) : RenderNode
data class RenderSpacer(val box: BoxStyle) : RenderNode

data class RenderPlan(val backgroundArgb: Int, val cornerRadiusDp: Float, val root: RenderNode)

object LayoutEngine {
    /** Resolves [doc] for a widget currently [widthDp] x [heightDp] in size. */
    fun resolve(doc: WidgetDocument, widthDp: Float, heightDp: Float): RenderPlan {
        val tokens = doc.tokens
        val background = StyleEngine.parseColor(tokens.getValue("background").trim(), "background")
        val radius = StyleEngine.parseNumber(tokens.getValue("cornerRadius").trim(), "cornerRadius", 0f, 64f)
        // The root is never hidden: the parser rejects showWhen on it.
        val root = resolveNode(doc.root, tokens, widthDp, heightDp)
            ?: RenderContainer(ContainerKind.BOX, BoxStyle(), HAlign.START, VAlign.TOP, emptyList())
        return RenderPlan(background, radius, root)
    }

    /** All image sources referenced anywhere in the tree (for asset preloading). */
    fun imageSources(doc: WidgetDocument): Set<String> {
        val found = linkedSetOf<String>()
        fun walk(node: WidgetNode) {
            when (node) {
                is ImageNode -> found += node.src
                is ColumnNode -> node.children.forEach(::walk)
                is RowNode -> node.children.forEach(::walk)
                is BoxNode -> node.children.forEach(::walk)
                is TextNode, is SpacerNode -> Unit
            }
        }
        walk(doc.root)
        return found
    }

    private fun resolveNode(node: WidgetNode, tokens: Map<String, String>, w: Float, h: Float): RenderNode? {
        if (node.showWhen?.matches(w, h) == false) return null
        val box = StyleEngine.resolveBox(node.style, tokens)
        return when (node) {
            is ColumnNode -> container(ContainerKind.COLUMN, node.style, box, node.children, tokens, w, h)
            is RowNode -> container(ContainerKind.ROW, node.style, box, node.children, tokens, w, h)
            is BoxNode -> container(ContainerKind.BOX, node.style, box, node.children, tokens, w, h)
            is TextNode -> RenderText(node.text, box, StyleEngine.resolveText(node.style, tokens))
            is ImageNode -> RenderImage(node.src, node.contentDescription, box, StyleEngine.resolveImageScale(node.style, tokens))
            is SpacerNode -> RenderSpacer(box)
        }
    }

    private fun container(
        kind: ContainerKind,
        style: Map<String, String>,
        box: BoxStyle,
        children: List<WidgetNode>,
        tokens: Map<String, String>,
        w: Float,
        h: Float
    ): RenderNode {
        val cs = StyleEngine.resolveContainer(style, tokens)
        val visible = children.mapNotNull { resolveNode(it, tokens, w, h) }
        val withSpacing = if (cs.spacingDp > 0f && kind != ContainerKind.BOX) {
            // Glance has no "spacing" parameter, so insert explicit spacers between visible children.
            val gap = when (kind) {
                ContainerKind.COLUMN -> BoxStyle(height = Dim.Fixed(cs.spacingDp))
                else -> BoxStyle(width = Dim.Fixed(cs.spacingDp))
            }
            buildList {
                visible.forEachIndexed { index, child ->
                    if (index > 0) add(RenderSpacer(gap))
                    add(child)
                }
            }
        } else visible
        return RenderContainer(kind, box, cs.hAlign, cs.vAlign, withSpacing)
    }
}
