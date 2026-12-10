package com.kyu.widgetstudio.runtime

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.kyu.widgetstudio.instances.WidgetInstances
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The single registered receiver; every imported package is rendered through it. */
class DynamicWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DynamicWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        // The user removed instances from the home screen: forget their package bindings.
        // goAsync() returns null if Glance's own onDeleted already claimed the broadcast, so stay null-safe.
        val pending: PendingResult? = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WidgetInstances.unbind(context.applicationContext, appWidgetIds)
            } finally {
                pending?.finish()
            }
        }
    }
}
