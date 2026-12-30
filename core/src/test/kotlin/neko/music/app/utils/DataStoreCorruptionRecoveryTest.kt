package neko.music.app.utils

import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreCorruptionRecoveryTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun validPreferencesArePreservedAcrossReopenWithoutResetting() = runBlocking {
    val file = File(tempFolder.root, "settings.preferences_pb")
    val themeKey = stringPreferencesKey("theme_mode")

    val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store1 =
      PreferenceDataStoreFactory.create(
        corruptionHandler = createSettingsCorruptionHandler(),
        scope = scope1,
        produceFile = { file },
      )
    store1.edit { it[themeKey] = "pure_black" }
    scope1.cancel()

    val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val store2 =
      PreferenceDataStoreFactory.create(
        corruptionHandler = createSettingsCorruptionHandler(),
        scope = scope2,
        produceFile = { file },
      )
    assertEquals("pure_black", store2.data.first()[themeKey])
    scope2.cancel()
  }

  @Test
  fun corruptionHandlerReturnsEmptyDefaultsOnlyOnCorruptionException() = runBlocking {
    val handler = createSettingsCorruptionHandler()
    val recovered = handler.handleCorruption(CorruptionException("corrupted proto"))
    assertEquals(emptyPreferences(), recovered)
    assertTrue(recovered.asMap().isEmpty())
  }
}
