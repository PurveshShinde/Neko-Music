package neko.music.app.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NekoUpdateConfigTest {

  @Test
  fun `standard release without migration indicator does not require manual migration`() {
    val body =
      """
      ### What's Changed
      - Added Podcasts tab
      - Bug fixes and performance improvements
      """.trimIndent()

    assertFalse(NekoUpdateConfig.requiresManualMigration(body))
    assertFalse(NekoUpdateConfig.requiresManualMigration(null))
    assertFalse(NekoUpdateConfig.requiresManualMigration(""))
  }

  @Test
  fun `release containing HTML migration marker requires manual migration`() {
    val body =
      """
      ${NekoUpdateConfig.MANUAL_MIGRATION_MARKER}
      ## Important: One-Time Manual Update Required
      Please back up before uninstalling.
      """.trimIndent()

    assertTrue(NekoUpdateConfig.requiresManualMigration(body))
  }

  @Test
  fun `release containing alt marker or changelog flag requires manual migration`() {
    assertTrue(
      NekoUpdateConfig.requiresManualMigration(
        "Notice: ${NekoUpdateConfig.MANUAL_MIGRATION_ALT_MARKER}"
      )
    )
    assertTrue(
      NekoUpdateConfig.requiresManualMigration(
        releaseBody = "Normal notes",
        manualMigrationFromChangelog = true,
      )
    )
  }

  @Test
  fun `dismissed version suppresses startup prompt until a newer release arrives`() {
    assertTrue(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.0.5",
        latestVersion = "v0.0.6",
        dismissedVersion = "",
      )
    )
    assertFalse(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.0.5",
        latestVersion = "v0.0.6",
        dismissedVersion = "v0.0.6",
      )
    )
    assertTrue(
      NekoUpdateConfig.shouldShowUpdatePrompt(
        currentVersion = "0.0.5",
        latestVersion = "v0.0.7",
        dismissedVersion = "v0.0.6",
      )
    )
  }

  @Test
  fun `future release after migration uses normal update detection`() {
    assertTrue(NekoUpdateConfig.isNewerVersion("0.0.6", "v0.0.7"))
    assertFalse(NekoUpdateConfig.isNewerVersion("0.0.6", "v0.0.6"))
    assertFalse(NekoUpdateConfig.requiresManualMigration("### What's Changed\n- Normal update"))
  }

  @Test
  fun `releasePageUrl builds expected GitHub tag URL`() {
    assertEquals(
      "https://github.com/PurveshShinde/Neko-Music/releases/tag/v0.0.6",
      NekoUpdateConfig.releasePageUrl("v0.0.6"),
    )
  }
}
