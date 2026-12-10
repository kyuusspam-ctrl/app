package com.kyu.widgetstudio.packages

import android.content.Context
import android.net.Uri
import androidx.glance.appwidget.updateAll
import com.kyu.widgetstudio.assets.AssetManager
import com.kyu.widgetstudio.core.model.PackageFormatException
import com.kyu.widgetstudio.core.parser.WidgetParser
import com.kyu.widgetstudio.core.validator.EntryInfo
import com.kyu.widgetstudio.core.validator.PackageLimits
import com.kyu.widgetstudio.core.validator.PackageValidator
import com.kyu.widgetstudio.runtime.DynamicWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile

/**
 * Imports an untrusted ZIP into app-private storage.
 *
 * Pipeline: bounded copy -> validate every entry name BEFORE writing anything -> extract with
 * byte counting (declared sizes are never trusted) -> parse manifest and widget.json -> verify assets
 * -> atomically swap into place -> refresh any home-screen instances of the package.
 */
object PackageImporter {

    suspend fun importPackage(context: Context, uri: Uri): WidgetPackage = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val root = PackageRepository.root(app).also { it.mkdirs() }
        val archive = File.createTempFile("import-", ".zip", app.cacheDir)
        val staging = File(root, ".staging-${System.nanoTime()}")
        try {
            copyBounded(app, uri, archive)
            extract(archive, staging)

            val manifest = PackageValidator.parseManifest(File(staging, "manifest.json").readText())
            val document = WidgetParser.parse(File(staging, manifest.entry).readText())
            PackageValidator.checkAssets(document) { File(staging, it).isFile }
            File(staging, "config/settings.json").takeIf { it.isFile }?.let {
                PackageValidator.checkSettingsJson(it.readText())
            }
            for (dirName in listOf("assets/images", "assets/icons")) {
                File(staging, dirName).listFiles().orEmpty().filter { it.isFile }.forEach {
                    AssetManager.validateImage(it, "$dirName/${it.name}")
                }
            }

            PackageRepository.install(app, staging, manifest.id)
            // An update replaces the package under existing instances, so repaint them.
            runCatching { DynamicWidget().updateAll(app) }

            WidgetPackage(
                id = manifest.id,
                name = manifest.name,
                version = manifest.version,
                description = manifest.description,
                installDirectory = File(root, manifest.id).absolutePath
            )
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        } finally {
            archive.delete()
        }
    }

    private fun copyBounded(context: Context, uri: Uri, target: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw PackageFormatException("Cannot read the selected file")
        input.use { source ->
            target.outputStream().use { sink ->
                copyCounting(source, sink, PackageLimits.MAX_ARCHIVE_BYTES) {
                    PackageFormatException("Package is larger than ${PackageLimits.MAX_ARCHIVE_BYTES / (1024 * 1024)} MB")
                }
            }
        }
    }

    private fun extract(archive: File, staging: File) {
        val zip = try {
            ZipFile(archive)
        } catch (e: Exception) {
            throw PackageFormatException("The selected file is not a valid ZIP archive")
        }
        zip.use {
            val entries = zip.entries().toList()
            // Everything is validated up front; nothing touches the disk until the whole listing is safe.
            val plan = PackageValidator.planExtraction(entries.map { EntryInfo(it.name, it.isDirectory) })
            staging.mkdirs()
            val canonicalRoot = staging.canonicalPath + File.separator
            var totalBytes = 0L
            for (planned in plan) {
                val entry = zip.getEntry(planned.entryName)
                    ?: throw PackageFormatException("Entry vanished while reading: ${planned.path}")
                val target = File(staging, planned.path)
                // Defense in depth: the validator already forbids '..', this proves the result stays inside.
                if (!target.canonicalPath.startsWith(canonicalRoot)) throw PackageFormatException("Unsafe package path")
                target.parentFile?.mkdirs()
                val perFileLimit = PackageValidator.maxBytesFor(planned.path)
                zip.getInputStream(entry).use { source ->
                    target.outputStream().use { sink ->
                        totalBytes += copyCounting(source, sink, perFileLimit) {
                            PackageFormatException("${planned.path} is larger than ${perFileLimit / 1024} KB")
                        }
                    }
                }
                if (totalBytes > PackageLimits.MAX_TOTAL_BYTES) {
                    throw PackageFormatException("Package is larger than ${PackageLimits.MAX_TOTAL_BYTES / (1024 * 1024)} MB unpacked")
                }
            }
        }
    }

    /** Copies at most [limit] bytes; throws [tooBig] as soon as the real byte count exceeds it. */
    private inline fun copyCounting(
        source: InputStream,
        sink: OutputStream,
        limit: Long,
        tooBig: () -> PackageFormatException
    ): Long {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = source.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw tooBig()
            sink.write(buffer, 0, read)
        }
        return total
    }
}
