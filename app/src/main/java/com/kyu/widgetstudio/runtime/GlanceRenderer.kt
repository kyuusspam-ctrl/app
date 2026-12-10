package com.kyu.widgetstudio.runtime

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.kyu.widgetstudio.core.layout.ContainerKind
import com.kyu.widgetstudio.core.layout.RenderContainer
import com.kyu.widgetstudio.core.layout.RenderImage
import com.kyu.widgetstudio.core.layout.RenderNode
import com.kyu.widgetstudio.core.layout.RenderPlan
import com.kyu.widgetstudio.core.layout.RenderSpacer
import com.kyu.widgetstudio.core.layout.RenderText
import com.kyu.widgetstudio.core.style.BoxStyle
import com.kyu.widgetstudio.core.style.Dim
import com.kyu.widgetstudio.core.style.FontWeightSpec
import com.kyu.widgetstudio.core.style.HAlign
import com.kyu.widgetstudio.core.style.ImageScaleSpec
import com.kyu.widgetstudio.core.style.VAlign

/**
 * Maps the resolved [RenderPlan] 1:1 onto Jetpack Glance composables. It contains no widget-specific
 * logic and no decisions: everything was already resolved by the layout engine.
 */
@Composable
fun RenderPlanContent(plan: RenderPlan, bitmaps: Map<String, Bitmap>) {
    var modifier = GlanceModifier.fillMaxSize().background(Color(plan.backgroundArgb))
    // Rounded corners need Android 12+ (API 31); older launchers get square corners.
    if (plan.cornerRadiusDp > 0f) modifier = modifier.cornerRadius(plan.cornerRadiusDp.dp)
    Box(modifier = modifier) {
        RenderNodeContent(plan.root, bitmaps, Parent.None)
    }
}

/** Glance only offers weighting inside a Row/Column scope, so children carry their parent scope. */
private sealed interface Parent {
    data object None : Parent
    class InRow(val scope: RowScope) : Parent
    class InColumn(val scope: ColumnScope) : Parent
}

@Composable
private fun RenderNodeContent(node: RenderNode, bitmaps: Map<String, Bitmap>, parent: Parent) {
    when (node) {
        is RenderContainer -> when (node.kind) {
            ContainerKind.COLUMN -> Column(
                modifier = node.box.toModifier(parent),
                verticalAlignment = node.vAlign.toGlance(),
                horizontalAlignment = node.hAlign.toGlance()
            ) {
                node.children.forEach { RenderNodeContent(it, bitmaps, Parent.InColumn(this)) }
            }
            ContainerKind.ROW -> Row(
                modifier = node.box.toModifier(parent),
                horizontalAlignment = node.hAlign.toGlance(),
                verticalAlignment = node.vAlign.toGlance()
            ) {
                node.children.forEach { RenderNodeContent(it, bitmaps, Parent.InRow(this)) }
            }
            ContainerKind.BOX -> Box(
                modifier = node.box.toModifier(parent),
                contentAlignment = Alignment(node.hAlign.toGlance(), node.vAlign.toGlance())
            ) {
                node.children.forEach { RenderNodeContent(it, bitmaps, Parent.None) }
            }
        }
        is RenderText -> Text(
            text = node.text,
            modifier = node.box.toModifier(parent),
            style = TextStyle(
                color = ColorProvider(Color(node.spec.colorArgb)),
                fontSize = node.spec.fontSizeSp.sp,
                fontWeight = node.spec.weight.toGlance(),
                textAlign = node.spec.align.toTextAlign()
            ),
            maxLines = node.spec.maxLines
        )
        is RenderImage -> {
            val bitmap = bitmaps[node.src]
            if (bitmap != null) {
                Image(
                    provider = ImageProvider(bitmap),
                    contentDescription = node.contentDescription,
                    modifier = node.box.toModifier(parent),
                    contentScale = node.scale.toGlance()
                )
            }
        }
        is RenderSpacer -> Spacer(modifier = node.box.toModifier(parent))
    }
}

private fun BoxStyle.toModifier(parent: Parent): GlanceModifier {
    var m: GlanceModifier = GlanceModifier
    m = when (val w = width) {
        Dim.Wrap -> m
        Dim.Fill -> m.fillMaxWidth()
        is Dim.Fixed -> m.width(w.dp.dp)
    }
    m = when (val h = height) {
        Dim.Wrap -> m
        Dim.Fill -> m.fillMaxHeight()
        is Dim.Fixed -> m.height(h.dp.dp)
    }
    if (grow) {
        m = when (parent) {
            is Parent.InRow -> with(parent.scope) { m.defaultWeight() }
            is Parent.InColumn -> with(parent.scope) { m.defaultWeight() }
            Parent.None -> m
        }
    }
    // Order matters: background first so the padding sits inside the coloured area.
    backgroundArgb?.let { m = m.background(Color(it)) }
    if (cornerRadiusDp > 0f) m = m.cornerRadius(cornerRadiusDp.dp)
    val p = padding
    if (p.start > 0f || p.top > 0f || p.end > 0f || p.bottom > 0f) {
        m = m.padding(start = p.start.dp, top = p.top.dp, end = p.end.dp, bottom = p.bottom.dp)
    }
    return m
}

private fun HAlign.toGlance(): Alignment.Horizontal = when (this) {
    HAlign.START -> Alignment.Horizontal.Start
    HAlign.CENTER -> Alignment.Horizontal.CenterHorizontally
    HAlign.END -> Alignment.Horizontal.End
}

private fun VAlign.toGlance(): Alignment.Vertical = when (this) {
    VAlign.TOP -> Alignment.Vertical.Top
    VAlign.CENTER -> Alignment.Vertical.CenterVertically
    VAlign.BOTTOM -> Alignment.Vertical.Bottom
}

private fun HAlign.toTextAlign(): TextAlign = when (this) {
    HAlign.START -> TextAlign.Start
    HAlign.CENTER -> TextAlign.Center
    HAlign.END -> TextAlign.End
}

private fun FontWeightSpec.toGlance(): FontWeight = when (this) {
    FontWeightSpec.NORMAL -> FontWeight.Normal
    FontWeightSpec.MEDIUM -> FontWeight.Medium
    FontWeightSpec.BOLD -> FontWeight.Bold
}

private fun ImageScaleSpec.toGlance(): ContentScale = when (this) {
    ImageScaleSpec.FIT -> ContentScale.Fit
    ImageScaleSpec.CROP -> ContentScale.Crop
    ImageScaleSpec.FILL -> ContentScale.FillBounds
}
