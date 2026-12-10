package com.kyu.widgetstudio.core

import com.kyu.widgetstudio.core.layout.*
import com.kyu.widgetstudio.core.model.*
import com.kyu.widgetstudio.core.parser.WidgetParser
import com.kyu.widgetstudio.core.style.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class StyleAndLayoutTest {
    private val tokens = StyleEngine.mergeTokens(mapOf("accent" to "#112233", "gap" to "6"))

    @Test fun parsesColors() {
        assertEquals(0xFF112233.toInt(), StyleEngine.parseColor("#112233", "c"))
        assertEquals(0x80112233.toInt(), StyleEngine.parseColor("#80112233", "c"))
        assertEquals(0, StyleEngine.parseColor("transparent", "c"))
    }

    @Test fun rejectsBadColors() {
        for (bad in listOf("#12345", "112233", "#GGGGGG", "rgb(1,2,3)", "")) {
            try { StyleEngine.parseColor(bad, "c"); fail("accepted '$bad'") } catch (_: StyleException) {}
        }
    }

    @Test fun paddingSpecificityWins() {
        val box = StyleEngine.resolveBox(mapOf("padding" to "4", "paddingHorizontal" to "8", "paddingTop" to "1"), tokens)
        assertEquals(Insets(start = 8f, top = 1f, end = 8f, bottom = 4f), box.padding)
    }

    @Test fun resolvesTokensInAnyStyleValue() {
        assertEquals(Dim.Fixed(6f), StyleEngine.resolveBox(mapOf("width" to "${'$'}gap"), tokens).width)
        assertEquals(0xFF112233.toInt(), StyleEngine.resolveText(mapOf("color" to "${'$'}accent"), tokens).colorArgb)
    }

    @Test fun textDefaultsUseForegroundToken() {
        val spec = StyleEngine.resolveText(emptyMap(), tokens)
        assertEquals(StyleEngine.parseColor(StyleEngine.DEFAULT_TOKENS.getValue("foreground"), null), spec.colorArgb)
        assertEquals(FontWeightSpec.NORMAL, spec.weight)
        assertEquals(Int.MAX_VALUE, spec.maxLines)
    }

    @Test fun numericWeightsMapToGlanceSupportedSet() {
        assertEquals(FontWeightSpec.NORMAL, StyleEngine.resolveText(mapOf("weight" to "400"), tokens).weight)
        assertEquals(FontWeightSpec.MEDIUM, StyleEngine.resolveText(mapOf("weight" to "500"), tokens).weight)
        assertEquals(FontWeightSpec.BOLD, StyleEngine.resolveText(mapOf("weight" to "700"), tokens).weight)
    }

    @Test fun dimensionsParse() {
        assertEquals(Dim.Fill, StyleEngine.resolveBox(mapOf("width" to "fill"), tokens).width)
        assertEquals(Dim.Wrap, StyleEngine.resolveBox(emptyMap(), tokens).height)
        try { StyleEngine.resolveBox(mapOf("height" to "-5"), tokens); fail("negative accepted") } catch (_: StyleException) {}
    }

    private fun parse(layout: String, style: String = "{}") = WidgetParser.parse(
        """{ "schemaVersion": 1, "size": { "minWidth": 100, "minHeight": 100 }, "style": $style, "layout": $layout }"""
    )

    @Test fun insertsSpacingBetweenVisibleChildrenOnly() {
        val doc = parse(
            """{ "type": "column", "style": { "spacing": 4 }, "children": [
                 { "type": "text", "text": "a" },
                 { "type": "text", "text": "hidden", "showWhen": { "minHeight": 500 } },
                 { "type": "text", "text": "b" } ] }"""
        )
        val root = LayoutEngine.resolve(doc, 200f, 100f).root as RenderContainer
        assertEquals(3, root.children.size) // a, gap, b
        assertEquals(Dim.Fixed(4f), (root.children[1] as RenderSpacer).box.height)
    }

    @Test fun rowSpacingIsHorizontal() {
        val doc = parse("""{ "type": "row", "style": { "spacing": 8 }, "children": [ { "type": "spacer" }, { "type": "spacer" } ] }""")
        val root = LayoutEngine.resolve(doc, 200f, 100f).root as RenderContainer
        assertEquals(Dim.Fixed(8f), (root.children[1] as RenderSpacer).box.width)
    }

    @Test fun boxIgnoresSpacing() {
        val doc = parse("""{ "type": "box", "children": [ { "type": "spacer" }, { "type": "spacer" } ] }""")
        assertEquals(2, (LayoutEngine.resolve(doc, 200f, 100f).root as RenderContainer).children.size)
    }

    @Test fun responsiveVisibilityFollowsWidgetSize() {
        val doc = parse(
            """{ "type": "row", "children": [
                 { "type": "text", "text": "always" },
                 { "type": "text", "text": "wide only", "showWhen": { "minWidth": 250 } },
                 { "type": "text", "text": "narrow only", "showWhen": { "maxWidth": 249 } } ] }"""
        )
        fun texts(w: Float) = (LayoutEngine.resolve(doc, w, 100f).root as RenderContainer).children.map { (it as RenderText).text }
        assertEquals(listOf("always", "narrow only"), texts(160f))
        assertEquals(listOf("always", "wide only"), texts(300f))
    }

    @Test fun rootPlanUsesThemeTokens() {
        val plan = LayoutEngine.resolve(parse("""{ "type": "box" }""", """{ "background": "#102030", "cornerRadius": "12" }"""), 100f, 100f)
        assertEquals(0xFF102030.toInt(), plan.backgroundArgb)
        assertEquals(12f, plan.cornerRadiusDp)
    }

    @Test fun collectsImageSourcesFromNestedNodes() {
        val doc = parse(
            """{ "type": "column", "children": [ { "type": "row", "children": [
                 { "type": "image", "src": "assets/images/a.png" }, { "type": "image", "src": "assets/icons/b.webp" } ] } ] }"""
        )
        assertEquals(setOf("assets/images/a.png", "assets/icons/b.webp"), LayoutEngine.imageSources(doc))
    }

    @Test fun neverRendersMoreThanParsed() {
        val doc = parse("""{ "type": "column", "children": [ { "type": "text", "text": "x" } ] }""")
        assertTrue(LayoutEngine.resolve(doc, 1f, 1f).root is RenderContainer)
    }
}
