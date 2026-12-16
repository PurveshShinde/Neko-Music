/*
 * EchoMusic (2026)
 * © Chartreux Westia — github.com/koiverse
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package neko.music.app.spotify

import com.music.innertube.models.SongItem
import kotlin.math.abs
import neko.music.app.spotify.models.SpotifyPlaylist
import neko.music.app.spotify.models.SpotifyTrack

/**
 * Utility object for creating search queries from Spotify track data. The actual mapping to
 * Metrolist MediaMetadata is done in the app module where MediaMetadata class is available.
 */
object SpotifyMapper {

  // Pre-compiled regex patterns for title normalization (avoids re-creation on each call)
  private val FEAT_PATTERN = Regex("[(\\[]\\s*(?:feat|ft)\\.?\\s+[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
  private val GENERIC_BRACKET_PATTERN =
    Regex(
      "[(\\[]\\s*(?:official\\s+(?:music\\s+)?(?:audio|video|lyric\\s*video|visualizer)|audio|lyrics?|lyric\\s*video|explicit|hd|4k|hq|remaster(?:ed)?(?:\\s+\\d{4})?)\\s*[)\\]]",
      RegexOption.IGNORE_CASE,
    )
  private val TRAILING_REMASTER_PATTERN =
    Regex("\\s+-\\s+(?:remaster(?:ed)?(?:\\s+\\d{4})?|official\\s+(?:audio|video))$", RegexOption.IGNORE_CASE)
  private val NON_ALNUM_PATTERN = Regex("[^a-z0-9\\s]")
  private val MULTI_SPACE_PATTERN = Regex("\\s+")

  private const val NORM_CACHE_MAX_SIZE = 256
  private const val EARLY_EXIT_THRESHOLD = 0.95
  const val MIN_CONFIDENCE_THRESHOLD = 0.45

  private val VERSION_MODIFIERS =
    listOf(
      "slowed",
      "reverb",
      "sped up",
      "nightcore",
      "remix",
      "8d",
      "mashup",
      "cover",
      "karaoke",
      "instrumental",
      "tribute",
      "parody",
      "live",
      "acoustic",
    )

  /**
   * LRU cache for normalized strings. Avoids re-running 7 regex replacements on the same Spotify
   * title/artist across multiple candidate comparisons. Bounded to [NORM_CACHE_MAX_SIZE] entries to
   * limit memory usage.
   */
  private val normalizeCache =
    object : LinkedHashMap<String, String>(NORM_CACHE_MAX_SIZE, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
        size > NORM_CACHE_MAX_SIZE
    }

  /**
   * LRU cache for pre-computed bigram sets. Avoids re-creating Set<String> on every
   * stringSimilarity call for the same normalized string.
   */
  private val bigramCache =
    object : LinkedHashMap<String, Set<String>>(NORM_CACHE_MAX_SIZE, 0.75f, true) {
      override fun removeEldestEntry(
        eldest: MutableMap.MutableEntry<String, Set<String>>?
      ): Boolean = size > NORM_CACHE_MAX_SIZE
    }

  /**
   * Pre-computed data for one side of a match comparison. Created once per Spotify track and reused
   * across all candidates.
   */
  data class PrecomputedTrack(
    val normalizedTitle: String,
    val titleBigrams: Set<String>,
    val normalizedArtist: String,
    val artistBigrams: Set<String>,
    val durationMs: Int,
  )

  fun buildIsrcQuery(track: SpotifyTrack): String? =
    track.isrc?.trim()?.takeIf { it.isNotBlank() }?.let { "\"$it\"" }

  /**
   * Builds a YouTube search query from a Spotify track. The query is optimized for finding the
   * matching song on YouTube Music.
   */
  fun buildSearchQuery(track: SpotifyTrack): String {
    val artist = track.artists.firstOrNull()?.name.orEmpty()
    val title = track.name
    return if (artist.isEmpty()) title else "$title $artist".trim()
  }

  /**
   * Unified candidate selection across Spotify playback and Spotify import.
   * Returns null if no candidate meets [MIN_CONFIDENCE_THRESHOLD].
   */
  fun selectBestMatch(
    candidates: List<SongItem>,
    track: SpotifyTrack,
    hideExplicit: Boolean = false,
  ): SongItem? {
    val allowed = candidates.filter { !hideExplicit || !it.explicit }
    if (allowed.isEmpty()) return null

    var bestCandidate: SongItem? = null
    var bestScore = Double.NEGATIVE_INFINITY
    for (candidate in allowed) {
      val score = scoreCandidate(track, candidate)
      if (score > bestScore) {
        bestScore = score
        bestCandidate = candidate
      }
    }
    return bestCandidate?.takeIf { bestScore >= MIN_CONFIDENCE_THRESHOLD }
  }

  /**
   * Scores a YouTube Music [SongItem] against a [SpotifyTrack] on a unified confidence scale.
   */
  fun scoreCandidate(
    track: SpotifyTrack,
    candidate: SongItem,
  ): Double {
    val normTrackTitle = cachedNormalize(track.name)
    val normCandidateTitle = cachedNormalize(candidate.title)

    val titleBigram =
      bigramSimilarity(
        normTrackTitle,
        cachedBigrams(normTrackTitle),
        normCandidateTitle,
        cachedBigrams(normCandidateTitle),
      )
    val exactTitleBonus =
      if (normTrackTitle.isNotEmpty() && normTrackTitle == normCandidateTitle) 0.15 else 0.0
    val titleComponent = (titleBigram * 0.45) + exactTitleBonus

    val trackArtists =
      track.artists.map { cachedNormalize(it.name) }.filter { it.isNotBlank() }
    val candidateArtists =
      candidate.artists.map { cachedNormalize(it.name) }.filter { it.isNotBlank() }

    val artistOverlap =
      if (trackArtists.isEmpty()) {
        0.5
      } else {
        val matchedCount =
          trackArtists.count { spArtist ->
            candidateArtists.any { ytArtist ->
              ytArtist == spArtist ||
                ytArtist.contains(spArtist) ||
                spArtist.contains(ytArtist) ||
                bigramSimilarity(
                  spArtist,
                  cachedBigrams(spArtist),
                  ytArtist,
                  cachedBigrams(ytArtist),
                ) >= 0.75
            } || (candidateArtists.isEmpty() && normCandidateTitle.contains(spArtist))
          }
        matchedCount.toDouble() / trackArtists.size.toDouble()
      }
    val artistComponent = artistOverlap * 0.30

    val durationAdjustment = durationAdjustment(track.durationMs, candidate.duration)

    val trackAlbum = track.album?.name?.let { cachedNormalize(it) }.orEmpty()
    val candidateAlbum = candidate.album?.name?.let { cachedNormalize(it) }.orEmpty()
    val albumBonus =
      if (
        trackAlbum.isNotBlank() &&
          candidateAlbum.isNotBlank() &&
          (trackAlbum == candidateAlbum ||
            trackAlbum.contains(candidateAlbum) ||
            candidateAlbum.contains(trackAlbum))
      ) {
        0.05
      } else {
        0.0
      }

    val trackTitleLower = track.name.lowercase()
    val trackAlbumLower = track.album?.name?.lowercase().orEmpty()
    val candidateTitleLower = candidate.title.lowercase()
    var modifierPenalty = 0.0
    for (modifier in VERSION_MODIFIERS) {
      val inCandidate = containsModifierToken(candidateTitleLower, modifier)
      val inTarget =
        containsModifierToken(trackTitleLower, modifier) ||
          containsModifierToken(trackAlbumLower, modifier)
      if (inCandidate && !inTarget) {
        modifierPenalty += 0.35
      }
    }

    return titleComponent + artistComponent + durationAdjustment + albumBonus - modifierPenalty
  }

  private fun containsModifierToken(text: String, modifier: String): Boolean {
    if (!text.contains(modifier)) return false
    val pattern = Regex("(?<![a-z0-9])${Regex.escape(modifier)}(?![a-z0-9])")
    return pattern.containsMatchIn(text)
  }

  /** Returns the best thumbnail URL from a Spotify playlist, preferring medium resolution. */
  fun getPlaylistThumbnail(playlist: SpotifyPlaylist): String? {
    return playlist.images.let { images ->
      // Prefer 300x300 or similar medium size, fallback to first
      images.firstOrNull { it.width in 200..400 }?.url ?: images.firstOrNull()?.url
    }
  }

  /** Returns the best thumbnail URL from a Spotify track's album art. */
  fun getTrackThumbnail(track: SpotifyTrack): String? {
    return track.album?.images?.let { images ->
      images.firstOrNull { it.width in 200..400 }?.url ?: images.firstOrNull()?.url
    }
  }

  /**
   * Pre-computes normalized title/artist and their bigrams for a Spotify track. Call once before
   * scoring against multiple candidates to avoid redundant work.
   */
  fun precompute(
    title: String,
    artist: String,
    durationMs: Int,
  ): PrecomputedTrack {
    val normTitle = cachedNormalize(title)
    val normArtist = cachedNormalize(artist)
    return PrecomputedTrack(
      normalizedTitle = normTitle,
      titleBigrams = cachedBigrams(normTitle),
      normalizedArtist = normArtist,
      artistBigrams = cachedBigrams(normArtist),
      durationMs = durationMs,
    )
  }

  /**
   * Computes a match confidence score (0.0 - 1.0) between a Spotify track and a candidate result
   * based on title, artist, and duration similarity.
   */
  fun matchScore(
    spotifyTitle: String,
    spotifyArtist: String,
    spotifyDurationMs: Int,
    candidateTitle: String,
    candidateArtist: String,
    candidateDurationSec: Int?,
  ): Double {
    val normSpotifyTitle = cachedNormalize(spotifyTitle)
    val normCandidateTitle = cachedNormalize(candidateTitle)
    val normSpotifyArtist = cachedNormalize(spotifyArtist)
    val normCandidateArtist = cachedNormalize(candidateArtist)

    val titleScore =
      bigramSimilarity(
        normSpotifyTitle,
        cachedBigrams(normSpotifyTitle),
        normCandidateTitle,
        cachedBigrams(normCandidateTitle),
      )
    val artistScore =
      bigramSimilarity(
        normSpotifyArtist,
        cachedBigrams(normSpotifyArtist),
        normCandidateArtist,
        cachedBigrams(normCandidateArtist),
      )

    val durationScore = durationScore(spotifyDurationMs, candidateDurationSec)
    return titleScore * 0.45 + artistScore * 0.35 + durationScore * 0.20
  }

  /**
   * Scores a candidate against pre-computed Spotify track data. This is the fast path:
   * normalization and bigrams for the Spotify side are computed once and reused across all
   * candidates.
   */
  fun matchScorePrecomputed(
    precomputed: PrecomputedTrack,
    candidateTitle: String,
    candidateArtist: String,
    candidateDurationSec: Int?,
  ): Double {
    val normCandidateTitle = cachedNormalize(candidateTitle)
    val normCandidateArtist = cachedNormalize(candidateArtist)

    val titleScore =
      bigramSimilarity(
        precomputed.normalizedTitle,
        precomputed.titleBigrams,
        normCandidateTitle,
        cachedBigrams(normCandidateTitle),
      )
    val artistScore =
      bigramSimilarity(
        precomputed.normalizedArtist,
        precomputed.artistBigrams,
        normCandidateArtist,
        cachedBigrams(normCandidateArtist),
      )

    val durationScore = durationScore(precomputed.durationMs, candidateDurationSec)
    return titleScore * 0.45 + artistScore * 0.35 + durationScore * 0.20
  }

  /** Threshold above which we consider a match good enough to skip remaining candidates. */
  fun earlyExitThreshold(): Double = EARLY_EXIT_THRESHOLD

  private fun durationAdjustment(spotifyDurationMs: Int, candidateDurationSec: Int?): Double {
    if (candidateDurationSec == null || candidateDurationSec <= 0 || spotifyDurationMs <= 0) return 0.0
    val diff = abs(spotifyDurationMs / 1000 - candidateDurationSec)
    return when {
      diff <= 3 -> 0.20
      diff <= 7 -> 0.12
      diff <= 12 -> 0.0
      diff <= 25 -> -0.12
      else -> -0.30
    }
  }

  private fun durationScore(spotifyDurationMs: Int, candidateDurationSec: Int?): Double {
    if (candidateDurationSec == null || candidateDurationSec <= 0 || spotifyDurationMs <= 0) return 0.5
    val diff = abs(spotifyDurationMs / 1000 - candidateDurationSec)
    return when {
      diff <= 3 -> 1.0
      diff <= 7 -> 0.8
      diff <= 12 -> 0.5
      diff <= 25 -> 0.2
      else -> 0.0
    }
  }

  /** Normalizes a title for comparison, with synchronized LRU caching. */
  private fun cachedNormalize(title: String): String {
    synchronized(normalizeCache) {
      normalizeCache[title]?.let {
        return it
      }
    }
    val normalized = normalizeTitle(title)
    synchronized(normalizeCache) { normalizeCache[title] = normalized }
    return normalized
  }

  /** Returns cached bigrams for a normalized string. */
  private fun cachedBigrams(normalized: String): Set<String> {
    synchronized(bigramCache) {
      bigramCache[normalized]?.let {
        return it
      }
    }
    val bigrams = if (normalized.length < 2) emptySet() else normalized.windowed(2).toSet()
    synchronized(bigramCache) { bigramCache[normalized] = bigrams }
    return bigrams
  }

  internal fun normalizeTitle(title: String): String {
    return title
      .lowercase()
      .replace(FEAT_PATTERN, "")
      .replace(GENERIC_BRACKET_PATTERN, "")
      .replace(TRAILING_REMASTER_PATTERN, "")
      .replace(NON_ALNUM_PATTERN, "")
      .replace(MULTI_SPACE_PATTERN, " ")
      .trim()
  }

  /** Dice coefficient using pre-computed bigram sets. */
  private fun bigramSimilarity(
    a: String,
    bigramsA: Set<String>,
    b: String,
    bigramsB: Set<String>,
  ): Double {
    if (a == b) return 1.0
    if (bigramsA.isEmpty() || bigramsB.isEmpty()) return 0.0
    val intersection = bigramsA.count { it in bigramsB }
    return (2.0 * intersection) / (bigramsA.size + bigramsB.size)
  }
}
