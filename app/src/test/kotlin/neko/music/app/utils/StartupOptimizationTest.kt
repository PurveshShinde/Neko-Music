package neko.music.app.utils

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import neko.music.app.ui.screens.computeHeroCarouselOverlayAlpha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StartupOptimizationTest {

  @Before
  fun clearMemoryCache() {
    preferenceMemoryCache.clear()
  }

  @Test
  fun preloadPreferenceCacheHandlesEmptyFreshInstallAndPopulatesSavedPrefs() = runBlocking {
    val context = RuntimeEnvironment.getApplication()
    val darkModeKey = stringPreferencesKey("test_dark_mode")
    val pureBlackKey = booleanPreferencesKey("test_pure_black")

    // Fresh install: empty DataStore leaves keys null cleanly.
    preloadPreferenceCache(context)
    assertNull(getCachedPreference(darkModeKey))
    assertNull(getCachedPreference(pureBlackKey))

    // Existing install: saved values are preloaded synchronously into memory cache.
    context.dataStore.edit { prefs ->
      prefs[darkModeKey] = "ON"
      prefs[pureBlackKey] = true
    }
    preferenceMemoryCache.clear()

    preloadPreferenceCache(context)

    assertEquals("ON", getCachedPreference(darkModeKey))
    assertEquals(true, getCachedPreference(pureBlackKey))
  }

  @Test
  fun heroCarouselOverlayHidesTextOnFlankingSliversAndShowsWhenCentered() {
    assertEquals(0f, computeHeroCarouselOverlayAlpha(size = 40f, minSize = 40f, maxSize = 300f), 0.001f)
    assertEquals(0f, computeHeroCarouselOverlayAlpha(size = 180f, minSize = 40f, maxSize = 300f), 0.001f)
    assertEquals(1f, computeHeroCarouselOverlayAlpha(size = 300f, minSize = 40f, maxSize = 300f), 0.001f)
    // Degenerate zero-span range remains safe without NaN.
    assertEquals(0f, computeHeroCarouselOverlayAlpha(size = 100f, minSize = 100f, maxSize = 100f), 0.001f)
  }
}
