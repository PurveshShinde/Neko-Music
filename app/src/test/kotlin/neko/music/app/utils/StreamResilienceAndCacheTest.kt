package neko.music.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import neko.music.app.ui.theme.AlbumPaletteCache
import neko.music.app.ui.theme.AlbumPaletteColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class StreamResilienceAndCacheTest {

  @Test
  fun hotStreamCacheBoundsAreConfiguredWithinSpec() {
    assertTrue(YTPlayerUtils.HOT_STREAM_CACHE_MAX_SIZE in 50..100)
    assertTrue(YTPlayerUtils.HOT_STREAM_TTL_MS in (30L * 60_000L)..(45L * 60_000L))
  }

  @Test
  fun effectiveMaxKbpsCapsBitrateWhenMetered() {
    assertEquals(320, YTPlayerUtils.effectiveMaxKbps(320, isMetered = false))
    assertEquals(160, YTPlayerUtils.effectiveMaxKbps(320, isMetered = true))
    assertEquals(128, YTPlayerUtils.effectiveMaxKbps(128, isMetered = true))
  }

  @Test
  fun isNetworkValidatedRequiresInternetAndValidatedCapabilities() {
    val context = RuntimeEnvironment.getApplication()
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val activeNetwork = cm.activeNetwork

    val unvalidatedCaps = NetworkCapabilities()
    (Shadows.shadowOf(unvalidatedCaps) as ShadowNetworkCapabilities)
      .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    Shadows.shadowOf(cm).setNetworkCapabilities(activeNetwork, unvalidatedCaps)
    assertFalse(YTPlayerUtils.isNetworkValidated(cm))

    val validatedCaps = NetworkCapabilities()
    val shadowValidated = Shadows.shadowOf(validatedCaps) as ShadowNetworkCapabilities
    shadowValidated.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    shadowValidated.addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    Shadows.shadowOf(cm).setNetworkCapabilities(activeNetwork, validatedCaps)
    assertTrue(YTPlayerUtils.isNetworkValidated(cm))
  }

  @Test
  fun albumPaletteCacheStoresAndReusesExtractedColors() {
    AlbumPaletteCache.clear()
    assertEquals(64, AlbumPaletteCache.MAX_ENTRIES)

    val url = "https://example.com/cover.jpg"
    val sentinel =
      AlbumPaletteColors(
        gradientColors = listOf(Color.Red, Color.Blue),
        glowColors = listOf(Color.Red),
      )
    AlbumPaletteCache.put(url, sentinel)

    val bmp = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)
    val result =
      kotlinx.coroutines.runBlocking {
        AlbumPaletteCache.getOrExtract(url, bmp, Color.Black.toArgb())
      }
    assertSame(sentinel, result)
  }
}
