package com.kyu.widgetstudio.runtime

import android.content.Context
import android.graphics.Bitmap
import com.kyu.widgetstudio.assets.AssetManager
import com.kyu.widgetstudio.core.layout.LayoutEngine
import com.kyu.widgetstudio.core.model.PackageFormatException
import com.kyu.widgetstudio.core.model.WidgetDocument
import com.kyu.widgetstudio.instances.WidgetInstances
import com.kyu.widgetstudio.packages.PackageRepository

/** What one home-screen instance should currently show. */
sealed interface WidgetLoadResult {
    class Ready(val document: WidgetDocument, val bitmaps: Map<String, Bitmap>) : WidgetLoadResult
    data object Unconfigured : WidgetLoadResult
    class Failed(val title: String, val detail: String) : WidgetLoadResult
}

object WidgetLoader {
    /** Blocking file work: call from Dispatchers.IO. Never throws; problems become [WidgetLoadResult.Failed]. */
    suspend fun load(context: Context, appWidgetId: Int): WidgetLoadResult {
        val packageId = WidgetInstances.packageFor(context, appWidgetId) ?: return WidgetLoadResult.Unconfigured
        return try {
            val loaded = PackageRepository.load(context, packageId)
            val bitmaps = AssetManager.loadBitmaps(loaded.directory, LayoutEngine.imageSources(loaded.document))
            WidgetLoadResult.Ready(loaded.document, bitmaps)
        } catch (e: PackageFormatException) {
            if (PackageRepository.exists(context, packageId)) {
                WidgetLoadResult.Failed("Widget can't be shown", e.message.orEmpty().take(120))
            } else {
                WidgetLoadResult.Failed("Widget removed", "Open Widget Studio to re-import it.")
            }
        } catch (e: Exception) {
            WidgetLoadResult.Failed("Widget error", e.javaClass.simpleName)
        }
    }
}
