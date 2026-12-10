package com.kyu.widgetstudio

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import com.kyu.widgetstudio.instances.WidgetInstances
import com.kyu.widgetstudio.packages.PackageImporter
import com.kyu.widgetstudio.packages.PackageRepository
import com.kyu.widgetstudio.packages.WidgetPackage
import com.kyu.widgetstudio.runtime.DynamicWidget
import com.kyu.widgetstudio.runtime.DynamicWidgetReceiver
import com.kyu.widgetstudio.ui.theme.WidgetStudioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WidgetStudioTheme {
                WidgetStudioScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetStudioScreen() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val packages = remember { mutableStateListOf<WidgetPackage>() }
    var status by remember { mutableStateOf("Import a .zip widget package to get started.") }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        val fresh = withContext(Dispatchers.IO) { PackageRepository.list(context) }
        packages.clear()
        packages.addAll(fresh)
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { PackageRepository.cleanupStale(context) }
        reload()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Checking package…"
                runCatching { PackageImporter.importPackage(context, uri) }
                    .onSuccess {
                        reload()
                        status = "Imported ${it.name} ${it.version}. Tap “Add to home screen” to place it."
                    }
                    .onFailure { status = "Import failed: ${it.message ?: "Invalid package"}" }
                busy = false
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Widget Studio") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                },
                text = { Text("Import widget") },
                icon = { Text("+") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Your widgets", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Import portable widget packages created with the Widget Studio format.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Card(Modifier.fillMaxWidth()) { Text(status, modifier = Modifier.padding(16.dp)) }
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (packages.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("No widgets imported yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(packages, key = { it.id }) { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                Text("v${item.version} · ${item.id}", style = MaterialTheme.typography.bodySmall)
                                if (item.description.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(item.description, style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        scope.launch { status = requestPin(context, item) }
                                    }) { Text("Add to home screen") }
                                    TextButton(onClick = {
                                        scope.launch {
                                            withContext(Dispatchers.IO) { PackageRepository.remove(context, item.id) }
                                            runCatching { DynamicWidget().updateAll(context) }
                                            reload()
                                            status = "Removed ${item.name}."
                                        }
                                    }) { Text("Remove") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Asks the launcher to pin a new Widget Studio widget; the configure screen binds it to [item]. */
private suspend fun requestPin(context: Context, item: WidgetPackage): String {
    val manager = AppWidgetManager.getInstance(context)
    if (!manager.isRequestPinAppWidgetSupported) {
        return "This launcher can't pin widgets from apps. Long-press the home screen, open Widgets, and add Widget Studio."
    }
    WidgetInstances.setPending(context, item.id)
    val requested = manager.requestPinAppWidget(ComponentName(context, DynamicWidgetReceiver::class.java), null, null)
    return if (requested) "Confirm the placement on your home screen." else "The launcher refused the request."
}
