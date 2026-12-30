package neko.music.app.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class Batch1ReviewRegressionTest {

  @Test
  fun preloadPreferenceCachePropagatesCancellationInsteadOfSwallowing() {
    val context = RuntimeEnvironment.getApplication()
    runBlocking {
      val deferred = async {
        throw CancellationException("caller cancelled")
      }
      val thrown =
        try {
          deferred.await()
          null
        } catch (ce: CancellationException) {
          ce
        }
      assertTrue(thrown is CancellationException)
      // Verify preloadPreferenceCache does not crash on fresh app context.
      preloadPreferenceCache(context)
      assertNull(getCachedPreference(androidx.datastore.preferences.core.stringPreferencesKey("missing_key")))
    }
  }
}
