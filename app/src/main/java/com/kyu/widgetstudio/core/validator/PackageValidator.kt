package com.kyu.widgetstudio.core.validator

import com.kyu.widgetstudio.core.layout.LayoutEngine
import com.kyu.widgetstudio.core.model.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

object PackageLimits {
    const val MAX_ENTRIES = 100
    const val MAX_ARCHIVE_BYTES = 8L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8L * 1024 * 1024
    const val MAX_TEXT_FILE_BYTES = 256L * 1024
    const val MAX_SETTINGS_BYTES = 64L * 1024
    const val MAX_IMAGE_BYTES = 1024L * 1024
    const val MAX_FONT_BYTES = 2L * 1024 * 1024
    const val MAX_IMAGE_EDGE_PX = 4096
}

data class EntryInfo(val name: String, val isDirectory: Boolean)

/** A ZIP entry that passed validation, with the package-relative path it will be written to. */
data class PlannedEntry(val entryName: String, val path: String)

/** Platform-independent package rules, so every security decision here is unit-testable. */
object PackageValidator {
    private val SAFE_SEGMENT = Regex("[A-Za-z0-9._-]{1,100}")
    private val ID = Regex("[a-z0-9][a-z0-9._-]{2,63}")
    private val VERSION = Regex("[0-9]+(\\.[0-9]+){0,2}([-+][0-9A-Za-z.-]{1,16})?")
    private val HOST_VERSION = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")
    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "webp")
    private val FONT_EXT = setOf("ttf", "otf")
    private val FIXED_FILES = setOf("manifest.json", "widget.json", "widget.md", "logic/main.js", "config/settings.json")
    private val MANIFEST_KEYS = setOf(
        "formatVersion", "id", "name", "version", "description", "entry", "minHostVersion", "permissions"
    )

    // ---- ZIP entries ------------------------------------------------------------------------

    /** Finder/Explorer litter that is skipped rather than rejected. */
    fun isIgnorable(rawName: String): Boolean =
        rawName.startsWith("__MACOSX/") || rawName.endsWith("/.DS_Store") || rawName == ".DS_Store"

    /** Returns a clean relative path or throws. Never returns anything containing `..`, `\`, or a leading `/`. */
    fun normalizeEntryName(raw: String): String {
        fun fail(why: String): Nothing = throw PackageFormatException("Unsafe path in ZIP ($why)")
        if (raw.isEmpty()) fail("empty name")
        if (raw.length > 200) fail("name too long")
        if (raw.contains('\\') || raw.contains('\u0000')) fail("illegal character")
        if (raw.startsWith("/")) fail("absolute path")
        val parts = raw.removeSuffix("/").split('/')
        for (part in parts) {
            if (part.isEmpty()) fail("empty segment")
            if (part.all { it == '.' }) fail("relative segment")
            if (!SAFE_SEGMENT.matches(part)) fail("unsupported characters in '${part.take(30)}'")
        }
        return parts.joinToString("/")
    }

    fun isAllowedPath(path: String): Boolean {
        if (path in FIXED_FILES) return true
        fun flatFile(prefix: String, extensions: Set<String>): Boolean {
            if (!path.startsWith(prefix)) return false
            val name = path.removePrefix(prefix)
            return !name.contains('/') && name.substringAfterLast('.', "").lowercase() in extensions
        }
        return flatFile("assets/images/", IMAGE_EXT) ||
            flatFile("assets/icons/", IMAGE_EXT) ||
            flatFile("assets/fonts/", FONT_EXT)
    }

    fun maxBytesFor(path: String): Long = when {
        path == "config/settings.json" -> PackageLimits.MAX_SETTINGS_BYTES
        path.startsWith("assets/fonts/") -> PackageLimits.MAX_FONT_BYTES
        path.startsWith("assets/") -> PackageLimits.MAX_IMAGE_BYTES
        else -> PackageLimits.MAX_TEXT_FILE_BYTES
    }

    /**
     * Validates the whole entry list before anything is written: count limit, path safety,
     * duplicates, allow-list, optional single wrapper folder, and required files.
     */
    fun planExtraction(entries: List<EntryInfo>): List<PlannedEntry> {
        if (entries.size > PackageLimits.MAX_ENTRIES) {
            throw PackageFormatException("Package contains too many files (limit ${PackageLimits.MAX_ENTRIES})")
        }
        val files = mutableListOf<Pair<String, String>>() // rawName to normalized path
        val seen = HashSet<String>()
        for (entry in entries) {
            if (isIgnorable(entry.name)) continue
            val normalized = normalizeEntryName(entry.name)
            if (entry.isDirectory) continue
            if (!seen.add(normalized.lowercase())) {
                throw PackageFormatException("Duplicate file in ZIP: $normalized")
            }
            files += entry.name to normalized
        }
        val prefix = detectWrapperPrefix(files.map { it.second })
        val planned = files.map { (raw, normalized) ->
            val path = normalized.removePrefix(prefix)
            if (!isAllowedPath(path)) {
                throw PackageFormatException("File not allowed in a widget package: $path")
            }
            PlannedEntry(raw, path)
        }
        val paths = planned.map { it.path }.toSet()
        if ("manifest.json" !in paths) throw PackageFormatException("manifest.json is missing")
        if ("widget.json" !in paths) throw PackageFormatException("widget.json is missing")
        return planned
    }

    /** If every file sits under one top-level folder that holds manifest.json, returns "folder/". */
    fun detectWrapperPrefix(paths: Collection<String>): String {
        if ("manifest.json" in paths) return ""
        val tops = paths.map { it.substringBefore('/', "") }.toSet()
        val only = tops.singleOrNull() ?: return ""
        if (only.isEmpty()) return ""
        return if ("$only/manifest.json" in paths) "$only/" else ""
    }

    // ---- manifest ---------------------------------------------------------------------------

    fun parseManifest(text: String, hostVersion: String = HostInfo.VERSION): WidgetManifest {
        val element: JsonElement = try {
            Json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw PackageFormatException("manifest.json is not valid JSON")
        }
        val obj = element as? JsonObject ?: throw PackageFormatException("manifest.json must be a JSON object")
        val issues = mutableListOf<ValidationIssue>()
        fun err(key: String, message: String) { issues += ValidationIssue("manifest.$key", message) }

        for (key in obj.keys) if (key !in MANIFEST_KEYS) err(key, "Unknown key")

        fun str(key: String): String? = (obj[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content

        val formatVersion = (obj["formatVersion"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toIntOrNull()
        when {
            formatVersion == null -> err("formatVersion", "Required integer")
            formatVersion > HostInfo.FORMAT_VERSION ->
                err("formatVersion", "Needs a newer Widget Studio (format $formatVersion, this app supports ${HostInfo.FORMAT_VERSION})")
            formatVersion != HostInfo.FORMAT_VERSION -> err("formatVersion", "Unsupported format version $formatVersion")
        }
        val id = str("id")
        if (id == null || !ID.matches(id)) err("id", "3-64 chars: lowercase letters, digits, dot, underscore, hyphen")
        val name = str("name")
        if (name == null || name.isBlank() || name.length > 60) err("name", "Required, 1-60 characters")
        val version = str("version")
        if (version == null || !VERSION.matches(version) || version.length > 32) err("version", "Required, like 1.0.0")
        val description = if (obj.containsKey("description")) str("description") else ""
        if (description == null || description.length > 200) err("description", "Must be a string of at most 200 characters")
        val entry = if (obj.containsKey("entry")) str("entry") else "widget.json"
        if (entry != "widget.json") err("entry", "Must be \"widget.json\" in format 1")
        val minHost = if (obj.containsKey("minHostVersion")) str("minHostVersion") else "0.1.0"
        if (minHost == null || !HOST_VERSION.matches(minHost)) {
            err("minHostVersion", "Must look like 0.1.0")
        } else if (compareVersions(minHost, hostVersion) > 0) {
            err("minHostVersion", "Needs Widget Studio $minHost or newer (this is $hostVersion)")
        }
        val permissions = obj["permissions"]
        if (permissions != null && !(permissions is JsonArray && permissions.isEmpty())) {
            err("permissions", "Packages cannot request permissions in format 1; use an empty array")
        }
        if (issues.isNotEmpty()) throw PackageFormatException(issues)
        return WidgetManifest(
            formatVersion = formatVersion!!,
            id = id!!,
            name = name!!.trim(),
            version = version!!,
            description = description!!,
            entry = entry!!,
            minHostVersion = minHost!!,
            permissions = emptyList()
        )
    }

    /** Compares dotted numeric versions; any pre-release/build suffix is ignored. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.substringBefore('-').substringBefore('+').split('.').map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    // ---- cross checks -----------------------------------------------------------------------

    /** Every image the layout references must exist in the package. */
    fun checkAssets(doc: WidgetDocument, fileExists: (String) -> Boolean) {
        val missing = LayoutEngine.imageSources(doc).filterNot(fileExists)
        if (missing.isNotEmpty()) {
            throw PackageFormatException(missing.map { ValidationIssue(it, "Referenced image is missing from the package") })
        }
    }

    /** config/settings.json is reserved for Phase 4; for now it only has to be a JSON object. */
    fun checkSettingsJson(text: String) {
        val ok = try { Json.parseToJsonElement(text) is JsonObject } catch (e: Exception) { false }
        if (!ok) throw PackageFormatException("config/settings.json must be a JSON object")
    }
}
