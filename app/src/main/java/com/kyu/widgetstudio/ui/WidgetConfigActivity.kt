package com.kyu.widgetstudio.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.lifecycleScope
import com.kyu.widgetstudio.instances.WidgetInstances
import com.kyu.widgetstudio.packages.PackageRepository
import com.kyu.widgetstudio.packages.WidgetPackage
import com.kyu.widgetstudio.runtime.DynamicWidget
import com.kyu.widgetstudio.ui.theme.WidgetStudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Launched by the home screen when a Widget Studio widget is added (or reconfigured). It binds the
 * new AppWidget ID to one installed package. Coming from "Add to home screen" in the library it
 * binds the already-chosen package without asking again.
 */
class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Cancelled unless the user picks something: the launcher then discards the widget.
        setResult(RESULT_CANCELED, resultIntent())
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        lifecycleScope.launch {
            val app = applicationContext
            val pending = WidgetInstances.consumePending(app)
            if (pending != null && withContext(Dispatchers.IO) { PackageRepository.exists(app, pending) }) {
                bindAndFinish(pending)
                return@launch
            }
            val packages = mutableStateListOf<WidgetPackage>()
            packages.addAll(withContext(Dispatchers.IO) { PackageRepository.list(app) })
            setContent {
                WidgetStudioTheme {
                    Scaffold { padding ->
                        Column(
                            modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Choose a widget", style = MaterialTheme.typography.headlineMedium)
                            if (packages.isEmpty()) {
                                Text(
                                    "No widgets installed yet. Open Widget Studio and import a package first.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(packages, key = { it.id }) { item ->
                                    Card(
                                        Modifier.fillMaxWidth().clickable {
                                            lifecycleScope.launch { bindAndFinish(item.id) }
                                        }
                                    ) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                                            Text("v${item.version}", style = MaterialTheme.typography.bodySmall)
                                            if (item.description.isNotBlank()) {
                                                Text(item.description, style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun bindAndFinish(packageId: String) {
        val app = applicationContext
        WidgetInstances.bind(app, appWidgetId, packageId)
        val glanceId = GlanceAppWidgetManager(app).getGlanceIdBy(appWidgetId)
        DynamicWidget().update(app, glanceId)
        setResult(RESULT_OK, resultIntent())
        finish()
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
}
