package neko.music.app.echomusic.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseChangelogParserTest {

  @Test
  fun `pre-update and post-update omit empty categories and preserve order`() {
    val sections =
      listOf(
        ChangelogSection("Bug Fixes", listOf("Fixed crash on launch (#12)")),
        ChangelogSection("Highlights", listOf("New personalized Home")),
        ChangelogSection("Contributors", listOf("@PurveshShinde: Implemented personalization (#15)")),
      )

    val notes =
      buildCategorizedReleaseNotes(
        version = "0.2.7",
        description = "Release summary",
        sections = sections,
      )

    val pre = notes.toPreUpdateSections()
    assertEquals(listOf("Highlights", "Bug Fixes"), pre.map { it.title })
    assertFalse(pre.any { it.title == "Playback" })

    val post = notes.toPostUpdateSections()
    assertEquals(listOf("Highlights", "Bug Fixes"), post.map { it.title })
    assertEquals(1, notes.contributors.size)
    assertEquals("PurveshShinde", notes.contributors.first().username)
    assertEquals("https://github.com/PurveshShinde", notes.contributors.first().profileUrl)
  }

  @Test
  fun `parseAllChangelogVersions extracts multiple historical releases`() {
    val md =
      """
      # Changelog

      ## [0.2.7] - 2026-12-06
      Major personalization update.
      ### Added
      - Personalized Home Screen

      ## [0.1.7] - 2026-12-05
      Spotify import and updater fixes.
      ### Fixed
      - Fixed 403 rate limit
      """.trimIndent()

    val versions = parseAllChangelogVersions(md)
    assertEquals(2, versions.size)
    assertEquals("0.2.7", versions[0].version)
    assertEquals("2026-12-06", versions[0].publishedAt)
    assertTrue(versions[0].addedRemoved.contains("Personalized Home Screen"))
    assertEquals("0.1.7", versions[1].version)
    assertTrue(versions[1].bugFixes.contains("Fixed 403 rate limit"))
  }
}
