package com.kyu.widgetstudio.runtime

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.kyu.widgetstudio.MainActivity
import com.kyu.widgetstudio.core.layout.LayoutEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The one generic Glance widget behind every imported package. Which package an instance shows is
 * looked up from its AppWidget ID, so no per-package receiver or recompilation is ever needed.
 */
class DynamicWidget : GlanceAppWidget() {
    // Exact: composition sees the real widget size, which drives responsive `showWhen` rules.
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val state = withContext(Dispatchers.IO) { WidgetLoader.load(context, appWidgetId) }
        provideContent { WidgetRoot(state) }
    }
}

@Composable
private fun WidgetRoot(state: WidgetLoadResult) {
    when (state) {
        is WidgetLoadResult.Ready -> {
            val size = LocalSize.current
            val plan = remember(state, size) {
                LayoutEngine.resolve(state.document, size.width.value, size.height.value)
            }
            RenderPlanContent(plan, state.bitmaps)
        }
        WidgetLoadResult.Unconfigured -> MessageCard("No widget chosen", "Tap to open Widget Studio.")
        is WidgetLoadResult.Failed -> MessageCard(state.title, state.detail)
    }
}

@Composable
private fun MessageCard(title: String, detail: String) {
    val context = LocalContext.current
    Box(
        modifier = GlanceModifier.fillMaxSize()
            .background(Color(0xFF1B1B1F))
            .cornerRadius(24.dp)
            .padding(12.dp)
            .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
        contentAlignment = Alignment.CenterStart
    ) {
        Column {
            Text(
                text = title,
                style = TextStyle(color = ColorProvider(Color(0xFFE3E2E6)), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            )
            Text(
                text = detail,
                style = TextStyle(color = ColorProvider(Color(0xFFC4C6D0)), fontSize = 12.sp)
            )
        }
    }
}
