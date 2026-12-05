package neko.music.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NekoUpdateConfigTest {

  @Test
  fun `dismissed version suppresses startup prompt until a newer release arrives`() {
    assertTrue(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.1.5",
        latestVersion = "v0.1.7",
        dismissedVersion = "",
      )
    )
    assertFalse(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.1.5",
        latestVersion = "v0.1.7",
        dismissedVersion = "v0.1.7",
      )
    )
    assertTrue(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.1.5",
        latestVersion = "v0.1.8",
        dismissedVersion = "v0.1.7",
      )
    )
  }

  @Test
  fun `isNewerVersion compares semantic versions accurately`() {
    assertTrue(NekoUpdateConfig.isNewerVersion("0.1.5", "v0.1.7"))
    assertFalse(NekoUpdateConfig.isNewerVersion("0.1.7", "v0.1.7"))
  }

  @Test
  fun `releasePageUrl builds expected GitHub tag URL`() {
    assertEquals(
      "https://github.com/PurveshShinde/Neko-Music/releases/tag/v0.1.7",
      NekoUpdateConfig.releasePageUrl("v0.1.7"),
    )
  }
}
