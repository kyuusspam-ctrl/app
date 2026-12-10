package com.kyu.widgetstudio.core

import com.kyu.widgetstudio.core.model.*
import com.kyu.widgetstudio.core.parser.WidgetParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WidgetParserTest {
    private fun doc(layout: String, style: String = "", extra: String = "", logic: String = "\"logic\": {}") = """
        { "schemaVersion": 1, "size": { "minWidth": 160, "minHeight": 80 },
          ${if (style.isNotEmpty()) "\"style\": $style," else ""} $extra
          "layout": $layout, $logic }
    """.trimIndent()

    private fun expectIssue(json: String, pathContains: String, messageContains: String = "") {
        try {
            WidgetParser.parse(json)
            fail("Expected PackageFormatException for $pathContains")
        } catch (e: PackageFormatException) {
            assertTrue(
                "No issue matching '$pathContains'/'$messageContains' in ${e.issues}",
                e.issues.any { it.path.contains(pathContains) && it.message.contains(messageContains) }
            )
        }
    }

    @Test fun parsesGuideExample() {
        val parsed = WidgetParser.parse(
            doc(
                """{ "type": "column", "style": { "padding": "16", "spacing": "4" }, "children": [
                     { "type": "text", "text": "GOOD MORNING", "style": { "fontSize": "12", "color": "${'$'}accent" } },
                     { "type": "text", "text": "08:45", "style": { "fontSize": "36", "weight": "bold" } } ] }""",
                style = """{ "background": "#151923", "foreground": "#F4F6FC", "accent": "#A8C7FA", "cornerRadius": "24" }"""
            )
        )
        assertEquals(1, parsed.schemaVersion)
        assertEquals(160, parsed.minWidthDp)
        assertEquals("#151923", parsed.tokens["background"])
        assertEquals(2, (parsed.root as ColumnNode).children.size)
    }

    @Test fun acceptsNumbersAndBooleansInStyle() {
        val parsed = WidgetParser.parse(doc("""{ "type": "text", "text": "x", "style": { "fontSize": 20, "grow": true } }"""))
        assertEquals("20", (parsed.root as TextNode).style["fontSize"])
        assertEquals("true", parsed.root.style["grow"])
    }

    @Test fun rejectsUnknownComponent() =
        expectIssue(doc("""{ "type": "webview" }"""), "layout.type", "Unknown component")

    @Test fun rejectsComponentNamesThatLookLikeClasses() =
        expectIssue(doc("""{ "type": "java.lang.Runtime" }"""), "layout.type", "Unknown component")

    @Test fun componentTypesAreCaseSensitive() =
        expectIssue(doc("""{ "type": "Column" }"""), "layout.type", "Unknown component")

    @Test fun rejectsUnknownNodeKey() =
        expectIssue(doc("""{ "type": "text", "text": "x", "onClick": "x" }"""), "layout.onClick", "Unknown key")

    @Test fun rejectsActionsInSchema1() =
        expectIssue(doc("""{ "type": "text", "text": "x", "action": "open" }"""), "layout.action", "not supported")

    @Test fun rejectsUnknownStyleKeyForType() =
        expectIssue(doc("""{ "type": "spacer", "style": { "color": "#FFFFFF" } }"""), "layout.style.color", "Not a valid style")

    @Test fun rejectsBadColorWithPath() =
        expectIssue(
            doc("""{ "type": "column", "children": [ { "type": "text", "text": "x", "style": { "color": "red" } } ] }"""),
            "layout.children[0].style.color", "Invalid color"
        )

    @Test fun rejectsOutOfRangeFontSize() =
        expectIssue(doc("""{ "type": "text", "text": "x", "style": { "fontSize": "9000" } }"""), "fontSize", "between")

    @Test fun rejectsUnknownToken() =
        expectIssue(doc("""{ "type": "text", "text": "x", "style": { "color": "${'$'}nope" } }"""), "style.color", "Unknown theme token")

    @Test fun rejectsTokenChains() =
        expectIssue(doc("""{ "type": "box" }""", style = """{ "accent": "${'$'}foreground" }"""), "style.accent", "cannot reference")

    @Test fun rejectsRemoteImages() =
        expectIssue(doc("""{ "type": "image", "src": "https://evil.example/a.png" }"""), "layout.src", "Must look like assets/images")

    @Test fun rejectsImageTraversal() =
        expectIssue(doc("""{ "type": "image", "src": "assets/images/../../manifest.json" }"""), "layout.src")

    @Test fun rejectsSvgImages() =
        expectIssue(doc("""{ "type": "image", "src": "assets/images/a.svg" }"""), "layout.src")

    @Test fun rejectsNonEmptyLogic() =
        expectIssue(doc("""{ "type": "box" }""", logic = "\"logic\": { \"onUpdate\": \"x\" }"), "logic", "Reserved")

    @Test fun rejectsFutureSchema() {
        val json = doc("""{ "type": "box" }""").replace("\"schemaVersion\": 1", "\"schemaVersion\": 2")
        expectIssue(json, "schemaVersion", "newer Widget Studio")
    }

    @Test fun rejectsInvalidJsonWithoutCrashing() =
        expectIssue("{ not json", "widget.json", "Invalid JSON")

    @Test fun rejectsDeepNesting() {
        var layout = """{ "type": "box" }"""
        repeat(WidgetParser.MAX_DEPTH + 2) { layout = """{ "type": "box", "children": [ $layout ] }""" }
        expectIssue(doc(layout), "layout", "deeper")
    }

    @Test fun rejectsTooManyNodes() {
        val kids = (1..WidgetParser.MAX_NODES + 5).joinToString(",") { """{ "type": "spacer" }""" }
        expectIssue(doc("""{ "type": "column", "children": [ $kids ] }"""), "layout", "Too many components")
    }

    @Test fun rejectsShowWhenOnRoot() =
        expectIssue(doc("""{ "type": "box", "showWhen": { "minWidth": 100 } }"""), "layout.showWhen", "always visible")

    @Test fun reportsSeveralIssuesAtOnce() {
        try {
            WidgetParser.parse(doc("""{ "type": "column", "children": [
                { "type": "text", "text": "a", "style": { "color": "bad" } },
                { "type": "nope" } ] }"""))
            fail("expected failure")
        } catch (e: PackageFormatException) {
            assertTrue(e.issues.size >= 2)
        }
    }
}
