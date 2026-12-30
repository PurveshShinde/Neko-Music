package neko.music.app.utils

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import neko.music.app.extensions.toEnum
import kotlin.properties.ReadOnlyProperty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import timber.log.Timber

internal fun createSettingsCorruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
  ReplaceFileCorruptionHandler { ex ->
    Timber.tag("DataStore").e(ex, "Preferences DataStore corrupted; restoring safe empty defaults")
    emptyPreferences()
  }

val Context.dataStore: DataStore<Preferences> by
  preferencesDataStore(
    name = "settings",
    corruptionHandler = createSettingsCorruptionHandler(),
  )

operator fun <T> DataStore<Preferences>.get(key: Preferences.Key<T>): T? =
  runBlocking(Dispatchers.IO) {
    try {
      data.first()[key]
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.tag("DataStore").e(e, "Failed reading preference key=${key.name}")
      null
    }
  }

fun <T> DataStore<Preferences>.get(
  key: Preferences.Key<T>,
  defaultValue: T,
): T =
  runBlocking(Dispatchers.IO) {
    try {
      data.first()[key]
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Timber.tag("DataStore").e(e, "Failed reading preference key=${key.name}")
      null
    } ?: defaultValue
  }

fun <T> preference(
  context: Context,
  key: Preferences.Key<T>,
  defaultValue: T,
) =
  ReadOnlyProperty<Any?, T> { _, _ ->
    (try {
      context.dataStore[key]
    } catch (e: Exception) {
      null
    }) ?: defaultValue
  }

inline fun <reified T : Enum<T>> enumPreference(
  context: Context,
  key: Preferences.Key<String>,
  defaultValue: T,
) =
  ReadOnlyProperty<Any?, T> { _, _ ->
    (try {
        context.dataStore[key]
      } catch (e: Exception) {
        null
      })
      .toEnum(defaultValue)
  }
