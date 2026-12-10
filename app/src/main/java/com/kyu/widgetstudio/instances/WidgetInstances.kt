package com.kyu.widgetstudio.instances

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.instanceDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget_instances")

/**
 * Maps Android AppWidget IDs to the package each instance shows. One shared receiver serves every
 * package, so this binding is what makes "multiple independent instances" possible. It lives in
 * DataStore, so it survives reboots and process death.
 */
object WidgetInstances {
    private const val PREFIX = "instance_"
    private const val PENDING_TTL_MS = 60_000L
    private val PENDING = stringPreferencesKey("pending_pin")

    private fun key(appWidgetId: Int) = stringPreferencesKey("$PREFIX$appWidgetId")

    suspend fun bind(context: Context, appWidgetId: Int, packageId: String) {
        context.applicationContext.instanceDataStore.edit { it[key(appWidgetId)] = packageId }
    }

    suspend fun packageFor(context: Context, appWidgetId: Int): String? =
        context.applicationContext.instanceDataStore.data.first()[key(appWidgetId)]

    suspend fun unbind(context: Context, appWidgetIds: IntArray) {
        context.applicationContext.instanceDataStore.edit { prefs ->
            appWidgetIds.forEach { prefs.remove(key(it)) }
        }
    }

    suspend fun countFor(context: Context, packageId: String): Int =
        context.applicationContext.instanceDataStore.data.first().asMap()
            .count { (k, v) -> k.name.startsWith(PREFIX) && v == packageId }

    /** "Add to home screen" from the library: remembered briefly so the configure screen can skip the picker. */
    suspend fun setPending(context: Context, packageId: String) {
        context.applicationContext.instanceDataStore.edit {
            it[PENDING] = "$packageId|${System.currentTimeMillis()}"
        }
    }

    /** Returns the pending package id once, if it was requested within the last minute. */
    suspend fun consumePending(context: Context): String? {
        var result: String? = null
        context.applicationContext.instanceDataStore.edit { prefs ->
            val raw = prefs[PENDING] ?: return@edit
            prefs.remove(PENDING)
            val id = raw.substringBefore('|')
            val stamp = raw.substringAfter('|', "").toLongOrNull() ?: return@edit
            if (System.currentTimeMillis() - stamp <= PENDING_TTL_MS) result = id
        }
        return result
    }
}
