package neko.music.app.utils

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import neko.music.app.extensions.toEnum
import timber.log.Timber

@PublishedApi internal val preferenceMemoryCache = ConcurrentHashMap<Preferences.Key<*>, Any>()

suspend fun preloadPreferenceCache(context: Context) {
  try {
    val prefs = context.dataStore.data.first()
    prefs.asMap().forEach { (key, value) ->
      preferenceMemoryCache[key] = value
    }
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Timber.tag("DataStore").e(e, "Failed preloading preference cache")
  }
}

@Suppress("UNCHECKED_CAST")
fun <T> getCachedPreference(key: Preferences.Key<T>): T? = preferenceMemoryCache[key] as? T

@Composable
fun <T> rememberPreference(
  key: Preferences.Key<T>,
  defaultValue: T,
): MutableState<T> {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()

  val initialValue =
    remember(key, defaultValue) {
      val cached = preferenceMemoryCache[key]
      if (
        cached != null &&
          defaultValue != null &&
          ((defaultValue is Set<*> && cached is Set<*>) || cached::class == defaultValue::class)
      ) {
        @Suppress("UNCHECKED_CAST")
        cached as T
      } else {
        defaultValue
      }
    }

  val state =
    remember(key) {
        context.dataStore.data
          .map { prefs ->
            val value =
              try {
                prefs[key]
              } catch (e: Exception) {
                null
              }
            val resolved =
              if (
                value != null &&
                  defaultValue != null &&
                  (defaultValue !is Set<*>) &&
                  value::class != defaultValue::class
              ) {
                defaultValue
              } else {
                (value ?: defaultValue) as T
              }
            if (resolved != null) {
              preferenceMemoryCache[key] = resolved
            } else {
              preferenceMemoryCache.remove(key)
            }
            resolved
          }
          .distinctUntilChanged()
      }
      .collectAsState(initial = initialValue)

  return remember(key) {
    object : MutableState<T> {
      override var value: T
        get() = state.value
        set(value) {
          if (value != null) {
            preferenceMemoryCache[key] = value
          } else {
            preferenceMemoryCache.remove(key)
          }
          coroutineScope.launch {
            try {
              context.dataStore.edit { it[key] = value }
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              Timber.tag("DataStore").e(e, "Failed writing preference key=${key.name}")
            }
          }
        }

      override fun component1() = value

      override fun component2(): (T) -> Unit = { value = it }
    }
  }
}

@Composable
inline fun <reified T : Enum<T>> rememberEnumPreference(
  key: Preferences.Key<String>,
  defaultValue: T,
): MutableState<T> {
  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()

  val initialValue =
    remember(key, defaultValue) {
      (preferenceMemoryCache[key] as? String).toEnum(defaultValue = defaultValue)
    }

  val state =
    remember(key) {
        context.dataStore.data
          .map { prefs ->
            val value =
              try {
                prefs[key]
              } catch (e: Exception) {
                null
              }
            val raw = if (value != null && value !is String) null else value as String?
            val resolved = raw.toEnum(defaultValue = defaultValue)
            preferenceMemoryCache[key] = resolved.name
            resolved
          }
          .distinctUntilChanged()
      }
      .collectAsState(initial = initialValue)

  return remember(key) {
    object : MutableState<T> {
      override var value: T
        get() = state.value
        set(value) {
          preferenceMemoryCache[key] = value.name
          coroutineScope.launch {
            try {
              context.dataStore.edit { it[key] = value.name }
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              Timber.tag("DataStore").e(e, "Failed writing enum preference key=${key.name}")
            }
          }
        }

      override fun component1() = value

      override fun component2(): (T) -> Unit = { value = it }
    }
  }
}
