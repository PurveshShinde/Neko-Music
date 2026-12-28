package neko.music.app.viewmodels

data class LyricSnippetMatch(
  val snippet: String,
  val score: Int,
  val isExactPhrase: Boolean,
  val highlightTokens: List<String>,
)

/**
 * Pure-Kotlin helper that strips LRC timestamps/metadata tags and extracts the best matching
 * lyric line (or adjacent two-line couplet) for a user's lyric search query.
 */
object LyricsSearchMatcher {
  private val LRC_TAG_REGEX = Regex("""\[[^\]]*\]|<[^>]*>""")
  private val NON_WORD_REGEX = Regex("""[^\p{L}\p{N}\s']""")
  private val MULTI_SPACE_REGEX = Regex("""\s+""")

  fun stripLrcMetadataAndTimestamps(rawLyrics: String): List<String> {
    if (rawLyrics.isBlank()) return emptyList()
    return rawLyrics
      .lineSequence()
      .map { LRC_TAG_REGEX.replace(it, " ").trim() }
      .filter { it.isNotBlank() }
      .toList()
  }

  fun normalizeForMatch(text: String): String {
    val cleaned = NON_WORD_REGEX.replace(text.lowercase(), " ")
    return MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
  }

  fun extractQueryTokens(query: String): List<String> {
    val normalized = normalizeForMatch(query)
    if (normalized.isBlank()) return emptyList()
    return normalized
      .split(' ')
      .filter { it.isNotBlank() && (it.length >= 2 || normalized.length <= 2) }
      .distinct()
  }

  fun extractBestSnippet(rawLyrics: String, query: String): LyricSnippetMatch? {
    val lines = stripLrcMetadataAndTimestamps(rawLyrics)
    if (lines.isEmpty()) return null

    val normalizedQuery = normalizeForMatch(query)
    if (normalizedQuery.length < 2) return null
    val tokens = extractQueryTokens(query)
    if (tokens.isEmpty()) return null

    var bestMatch: LyricSnippetMatch? = null

    fun considerCandidate(candidate: LyricSnippetMatch) {
      val current = bestMatch
      if (current == null || candidate.score > current.score) {
        bestMatch = candidate
      }
    }

    // Pass 1: single line matches
    for (line in lines) {
      val normLine = normalizeForMatch(line)
      if (normLine.contains(normalizedQuery)) {
        considerCandidate(
          LyricSnippetMatch(
            snippet = line,
            score = 100,
            isExactPhrase = true,
            highlightTokens = tokens,
          )
        )
        break
      }

      val matchedTokens = tokens.filter { token -> normLine.contains(token) }
      val coverage = matchedTokens.size.toFloat() / tokens.size.toFloat()
      if ((tokens.size == 1 && matchedTokens.size == 1 && tokens[0].length >= 3) ||
        (tokens.size >= 2 && matchedTokens.size >= 2 && coverage >= 0.60f)
      ) {
        val score = (55 + (coverage * 25f).toInt()).coerceIn(55, 80)
        considerCandidate(
          LyricSnippetMatch(
            snippet = line,
            score = score,
            isExactPhrase = false,
            highlightTokens = matchedTokens,
          )
        )
      }
    }

    // Pass 2: consecutive 2-line couplets when exact single-line didn't already hit 100
    if ((bestMatch?.score ?: 0) < 100 && lines.size >= 2) {
      for (i in 0 until lines.lastIndex) {
        val combinedRaw = "${lines[i]}\n${lines[i + 1]}"
        val normCombined = normalizeForMatch("${lines[i]} ${lines[i + 1]}")
        if (normCombined.contains(normalizedQuery)) {
          considerCandidate(
            LyricSnippetMatch(
              snippet = combinedRaw,
              score = 90,
              isExactPhrase = true,
              highlightTokens = tokens,
            )
          )
          break
        }

        val matchedTokens = tokens.filter { token -> normCombined.contains(token) }
        val coverage = matchedTokens.size.toFloat() / tokens.size.toFloat()
        if (tokens.size >= 2 && matchedTokens.size >= 2 && coverage >= 0.65f) {
          val score = (45 + (coverage * 22f).toInt()).coerceIn(45, 67)
          considerCandidate(
            LyricSnippetMatch(
              snippet = combinedRaw,
              score = score,
              isExactPhrase = false,
              highlightTokens = matchedTokens,
            )
          )
        }
      }
    }

    return bestMatch
  }
}
