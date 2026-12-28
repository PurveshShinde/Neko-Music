package neko.music.app.viewmodels

import neko.music.app.constants.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSearchMatcherTest {

  @Test
  fun stripsLrcTimestampsAndMetadataTags() {
    val raw =
      """
      [ti:Test Track]
      [ar:Test Artist]
      [00:12.34]Waiting in the pouring rain
      [00:16.80]<00:17.10>Calling out your name again
      """.trimIndent()

    val lines = LyricsSearchMatcher.stripLrcMetadataAndTimestamps(raw)
    assertEquals(
      listOf("Waiting in the pouring rain", "Calling out your name again"),
      lines,
    )
  }

  @Test
  fun matchesExactPhraseAndMultiLineCouplets() {
    val raw =
      """
      [00:08.00]I saw the city lights below
      [00:11.50]Hello from the
      [00:13.20]other side tonight
      """.trimIndent()

    val single = LyricsSearchMatcher.extractBestSnippet(raw, "city lights below")
    assertNotNull(single)
    assertTrue(single!!.isExactPhrase)
    assertEquals(100, single.score)
    assertEquals("I saw the city lights below", single.snippet)

    val splitAcrossLines = LyricsSearchMatcher.extractBestSnippet(raw, "from the other side")
    assertNotNull(splitAcrossLines)
    assertTrue(splitAcrossLines!!.isExactPhrase)
    assertTrue(splitAcrossLines.snippet.contains("Hello from the"))
    assertTrue(splitAcrossLines.snippet.contains("other side tonight"))
  }

  @Test
  fun matchesPartialTokenOverlapAndReturnsNullWhenUnrelated() {
    val raw = "Dancing through the midnight sky until the morning light"

    val fuzzy = LyricsSearchMatcher.extractBestSnippet(raw, "midnight morning sky")
    assertNotNull(fuzzy)
    assertFalse(fuzzy!!.isExactPhrase)
    assertTrue(fuzzy.highlightTokens.containsAll(listOf("midnight", "morning", "sky")))

    val unrelated = LyricsSearchMatcher.extractBestSnippet(raw, "ocean waves forever")
    assertNull(unrelated)
  }

  @Test
  fun searchSourceCyclesCleanlyAcrossGlobalLibraryAndLyrics() {
    assertEquals(SearchSource.LOCAL, SearchSource.ONLINE.toggle())
    assertEquals(SearchSource.LYRICS, SearchSource.LOCAL.toggle())
    assertEquals(SearchSource.ONLINE, SearchSource.LYRICS.toggle())
  }
}
