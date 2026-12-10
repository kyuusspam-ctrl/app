package com.kyu.widgetstudio.packages

import android.content.Context
import com.kyu.widgetstudio.core.model.PackageFormatException
import com.kyu.widgetstudio.core.model.WidgetManifest
import com.kyu.widgetstudio.core.parser.WidgetParser
import com.kyu.widgetstudio.core.validator.PackageValidator
import java.io.File

/**
 * Installed packages live in `filesDir/widget-packages/<id>/`. The directory contents are the
 * single source of truth (no separate index to drift out of sync).
 */
object PackageRepository {
    private val SAFE_ID = Regex("[a-z0-9][a-z0-9._-]{2,63}")

    fun root(context: Context): File = File(context.applicationContext.filesDir, "widget-packages")

    /** Directory for [id], or null if [id] is not a syntactically valid package id. */
    fun dirFor(context: Context, id: String): File? =
        if (SAFE_ID.matches(id)) File(root(context), id) else null

    fun list(context: Context): List<WidgetPackage> =
        root(context).listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { dir -> runCatching { summary(dir) }.getOrNull() }
            .sortedBy { it.name.lowercase() }

    fun exists(context: Context, id: String): Boolean = dirFor(context, id)?.isDirectory == true

    /** Parses and validates the installed package again. Throws [PackageFormatException] if it is missing or damaged. */
    fun load(context: Context, id: String): LoadedPackage {
        val dir = dirFor(context, id)?.takeIf { it.isDirectory }
            ?: throw PackageFormatException("Widget package '$id' is not installed")
        val manifest = readManifest(dir)
        val widgetJson = File(dir, manifest.entry)
        if (!widgetJson.isFile || widgetJson.length() > com.kyu.widgetstudio.core.validator.PackageLimits.MAX_TEXT_FILE_BYTES) {
            throw PackageFormatException("widget.json is missing or too large")
        }
        return LoadedPackage(manifest, WidgetParser.parse(widgetJson.readText()), dir)
    }

    /** Replaces any existing install of [id] with [staging]; restores the old one if the swap fails. */
    fun install(context: Context, staging: File, id: String) {
        val destination = dirFor(context, id) ?: throw PackageFormatException("Invalid widget id")
        val backup = File(root(context), ".old-${System.nanoTime()}")
        val hadOld = destination.exists()
        if (hadOld) check(destination.renameTo(backup)) { "Could not replace the existing package" }
        if (!staging.renameTo(destination)) {
            if (hadOld) backup.renameTo(destination)
            throw IllegalStateException("Could not install package")
        }
        if (hadOld) backup.deleteRecursively()
    }

    fun remove(context: Context, id: String) {
        dirFor(context, id)?.takeIf { it.isDirectory }?.deleteRecursively()
    }

    /** Deletes leftovers of interrupted imports. Safe to call at startup. */
    fun cleanupStale(context: Context) {
        root(context).listFiles().orEmpty()
            .filter { it.isDirectory && (it.name.startsWith(".staging-") || it.name.startsWith(".old-")) }
            .forEach { it.deleteRecursively() }
    }

    private fun summary(dir: File): WidgetPackage {
        val manifest = readManifest(dir)
        return WidgetPackage(manifest.id, manifest.name, manifest.version, manifest.description, dir.absolutePath)
    }

    private fun readManifest(dir: File): WidgetManifest {
        val file = File(dir, "manifest.json")
        if (!file.isFile || file.length() > com.kyu.widgetstudio.core.validator.PackageLimits.MAX_TEXT_FILE_BYTES) {
            throw PackageFormatException("manifest.json is missing or too large")
        }
        return PackageValidator.parseManifest(file.readText())
    }
}
