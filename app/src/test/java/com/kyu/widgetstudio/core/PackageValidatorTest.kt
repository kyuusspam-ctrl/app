package com.kyu.widgetstudio.core

import com.kyu.widgetstudio.core.model.*
import com.kyu.widgetstudio.core.parser.WidgetParser
import com.kyu.widgetstudio.core.validator.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PackageValidatorTest {
    private fun file(name: String) = EntryInfo(name, false)

    private fun assertRejected(block: () -> Unit) {
        try { block(); fail("Expected PackageFormatException") } catch (_: PackageFormatException) {}
    }

    @Test fun rejectsTraversalAndUnsafeNames() {
        val bad = listOf(
            "../evil.txt", "assets/../../evil.txt", "/etc/passwd", "a\\b.txt", "assets//x.png", "./manifest.json",
            "assets/images/..", "C:/x.png", "assets/images/a b.png", "assets/images/\u0000.png", "..."
        )
        for (name in bad) assertRejected { PackageValidator.normalizeEntryName(name) }
    }

    @Test fun planRejectsTraversalInsideAWholePackage() = assertRejected {
        PackageValidator.planExtraction(listOf(file("manifest.json"), file("widget.json"), file("../../escape.txt")))
    }

    @Test fun planRejectsFilesOutsideAllowList() {
        for (name in listOf("classes.dex", "lib/arm64/evil.so", "assets/images/a.svg", "assets/images/sub/a.png", "assets/x.png", "logic/other.js", "README.md")) {
            assertRejected { PackageValidator.planExtraction(listOf(file("manifest.json"), file("widget.json"), file(name))) }
        }
    }

    @Test fun planRequiresManifestAndWidget() {
        assertRejected { PackageValidator.planExtraction(listOf(file("widget.json"))) }
        assertRejected { PackageValidator.planExtraction(listOf(file("manifest.json"))) }
    }

    @Test fun planRejectsDuplicatesIncludingCaseVariants() = assertRejected {
        PackageValidator.planExtraction(listOf(file("manifest.json"), file("widget.json"), file("assets/images/a.png"), file("assets/images/A.png")))
    }

    @Test fun planEnforcesEntryLimit() = assertRejected {
        PackageValidator.planExtraction((0..PackageLimits.MAX_ENTRIES).map { file("assets/images/i$it.png") })
    }

    @Test fun planAcceptsFullPackageLayout() {
        val plan = PackageValidator.planExtraction(
            listOf(
                EntryInfo("assets/", true), file("manifest.json"), file("widget.json"), file("widget.md"), file("logic/main.js"),
                file("config/settings.json"), file("assets/images/bg.png"), file("assets/icons/i.WEBP"), file("assets/fonts/f.ttf")
            )
        )
        assertEquals(8, plan.size)
    }

    @Test fun stripsSingleWrapperFolder() {
        val plan = PackageValidator.planExtraction(
            listOf(file("my-widget/manifest.json"), file("my-widget/widget.json"), file("my-widget/assets/images/a.png"))
        )
        assertEquals(listOf("manifest.json", "widget.json", "assets/images/a.png"), plan.map { it.path })
        assertEquals("my-widget/manifest.json", plan.first().entryName)
    }

    @Test fun skipsMacOsLitter() {
        val plan = PackageValidator.planExtraction(
            listOf(file("manifest.json"), file("widget.json"), file("__MACOSX/._manifest.json"), file(".DS_Store"))
        )
        assertEquals(2, plan.size)
    }

    @Test fun perFileLimitsDependOnType() {
        assertTrue(PackageValidator.maxBytesFor("assets/fonts/a.ttf") > PackageValidator.maxBytesFor("assets/images/a.png"))
        assertEquals(PackageLimits.MAX_TEXT_FILE_BYTES, PackageValidator.maxBytesFor("widget.json"))
    }

    private val goodManifest = """{ "formatVersion": 1, "id": "studio.sample-clock", "name": "Sample Clock", "version": "1.0.0",
        "description": "d", "entry": "widget.json", "minHostVersion": "0.1.0", "permissions": [] }"""

    @Test fun parsesGoodManifest() {
        val m = PackageValidator.parseManifest(goodManifest)
        assertEquals("studio.sample-clock", m.id)
        assertEquals("widget.json", m.entry)
    }

    @Test fun manifestDefaultsOptionalFields() {
        val m = PackageValidator.parseManifest("""{ "formatVersion": 1, "id": "abc", "name": "N", "version": "1.2" }""")
        assertEquals("widget.json", m.entry)
        assertEquals("", m.description)
    }

    @Test fun rejectsBadManifests() {
        val cases = listOf(
            goodManifest.replace("\"id\": \"studio.sample-clock\"", "\"id\": \"../x\""),
            goodManifest.replace("\"id\": \"studio.sample-clock\"", "\"id\": \"AB\""),
            goodManifest.replace("\"permissions\": []", "\"permissions\": [\"INTERNET\"]"),
            goodManifest.replace("\"entry\": \"widget.json\"", "\"entry\": \"../../x.json\""),
            goodManifest.replace("\"formatVersion\": 1", "\"formatVersion\": 2"),
            goodManifest.replace("\"minHostVersion\": \"0.1.0\"", "\"minHostVersion\": \"9.0.0\""),
            goodManifest.replace("\"version\": \"1.0.0\"", "\"version\": \"\""),
            goodManifest.replace("\"name\": \"Sample Clock\"", "\"name\": \"\""),
            goodManifest.replace("}", ", \"surprise\": 1 }"),
            "[]", "not json"
        )
        for (c in cases) assertRejected { PackageValidator.parseManifest(c) }
    }

    @Test fun compareVersionsHandlesLengthsAndSuffixes() {
        assertTrue(PackageValidator.compareVersions("1.10.0", "1.9.9") > 0)
        assertEquals(0, PackageValidator.compareVersions("1.0", "1.0.0"))
        assertEquals(0, PackageValidator.compareVersions("1.0.0-beta", "1.0.0"))
        assertTrue(PackageValidator.compareVersions("0.2.0", "0.10.0") < 0)
    }

    @Test fun crossCheckFindsMissingImages() {
        val doc = WidgetParser.parse(
            """{ "schemaVersion": 1, "size": { "minWidth": 100, "minHeight": 100 },
                 "layout": { "type": "image", "src": "assets/images/a.png" } }"""
        )
        assertRejected { PackageValidator.checkAssets(doc) { false } }
        PackageValidator.checkAssets(doc) { it == "assets/images/a.png" }
    }

    @Test fun settingsMustBeAnObject() {
        PackageValidator.checkSettingsJson("{}")
        assertRejected { PackageValidator.checkSettingsJson("[]") }
        assertRejected { PackageValidator.checkSettingsJson("nope") }
    }

    @Test fun neverAllowsPermissionsBackdoor() = assertFalse(PackageValidator.isAllowedPath("AndroidManifest.xml"))
}
