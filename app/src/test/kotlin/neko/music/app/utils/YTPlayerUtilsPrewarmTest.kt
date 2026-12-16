package neko.music.app.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkInfo
import com.music.innertube.models.SongItem
import neko.music.app.viewmodels.heroCarouselPrefetchTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class YTPlayerUtilsPrewarmTest {

  private fun song(id: String) =
    SongItem(id = id, title = id, artists = emptyList(), thumbnail = "https://art/$id")

  @Suppress("DEPRECATION")
  private fun setNetworkMetered(
    connectivityManager: ConnectivityManager,
    metered: Boolean,
  ) {
    val type = if (metered) ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI
    val networkInfo =
      ShadowNetworkInfo.newInstance(
        NetworkInfo.DetailedState.CONNECTED,
        type,
        0,
        true,
        true,
      )
    Shadows.shadowOf(connectivityManager).setActiveNetworkInfo(networkInfo)
  }

  @Test
  fun shouldPrewarmBytesOnlyWhenUnmeteredAndDataSaverDisabled() {
    val context = RuntimeEnvironment.getApplication()
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    setNetworkMetered(cm, metered = false)
    assertTrue(YTPlayerUtils.shouldPrewarmBytes(cm, isDataSaver = false))
    assertFalse(YTPlayerUtils.shouldPrewarmBytes(cm, isDataSaver = true))

    setNetworkMetered(cm, metered = true)
    assertFalse(YTPlayerUtils.shouldPrewarmBytes(cm, isDataSaver = false))
    assertFalse(YTPlayerUtils.shouldPrewarmBytes(cm, isDataSaver = true))
  }

  @Test
  fun heroCarouselPrefetchTargetsBoundsChecksAndSelectsNeighbors() {
    assertEquals(emptyList<String>(), heroCarouselPrefetchTargets(emptyList(), 0))

    val one = listOf(song("a"))
    assertEquals(emptyList<String>(), heroCarouselPrefetchTargets(one, -1))
    assertEquals(emptyList<String>(), heroCarouselPrefetchTargets(one, 1))
    assertEquals(listOf("a"), heroCarouselPrefetchTargets(one, 0))

    val two = listOf(song("a"), song("b"))
    assertEquals(listOf("a", "b"), heroCarouselPrefetchTargets(two, 0))
    assertEquals(listOf("b", "a"), heroCarouselPrefetchTargets(two, 1))

    val four = listOf(song("a"), song("b"), song("c"), song("d"))
    assertEquals(listOf("a", "b", "d"), heroCarouselPrefetchTargets(four, 0))
    assertEquals(listOf("b", "c", "a"), heroCarouselPrefetchTargets(four, 1))
    assertEquals(listOf("d", "a", "c"), heroCarouselPrefetchTargets(four, 3))
  }
}
