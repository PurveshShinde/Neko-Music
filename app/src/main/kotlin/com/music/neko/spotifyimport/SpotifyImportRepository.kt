/*
 * EchoMusic (2026)
 * © Chartreux Westia — github.com/koiverse
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package neko.music.app.spotifyimport

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.music.innertube.YouTube
import com.music.innertube.models.SongItem
import dagger.hilt.android.qualifiers.ApplicationContext
import neko.music.app.R
import neko.music.app.constants.SpotifyAccessTokenExpiresAtKey
import neko.music.app.constants.SpotifyAccessTokenKey
import neko.music.app.constants.SpotifyAccountAvatarUrlKey
import neko.music.app.constants.SpotifyAccountNameKey
import neko.music.app.constants.SpotifySpDcKey
import neko.music.app.constants.SpotifySpKeyKey
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.PlaylistEntity
import neko.music.app.db.entities.PlaylistSongMap
import neko.music.app.db.entities.SpotifyTrackMatchEntity
import neko.music.app.models.MediaMetadata
import neko.music.app.models.toMediaMetadata
import neko.music.app.spotify.Spotify
import neko.music.app.spotify.SpotifyAuth
import neko.music.app.spotify.SpotifyMapper
import neko.music.app.spotify.SpotifySessionManager
import neko.music.app.spotify.models.SpotifyPlaylist
import neko.music.app.spotify.models.SpotifyPlaylistTracksRef
import neko.music.app.spotify.models.SpotifySession
import neko.music.app.spotify.models.SpotifyTrack
import neko.music.app.utils.clearWebAuthSession
import neko.music.app.utils.dataStore
import neko.music.app.utils.reportException
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@Singleton
class SpotifyImportRepository
@Inject
constructor(
  @ApplicationContext private val context: Context,
  private val database: MusicDatabase,
) {
  private val mapperMutex = Mutex()

  suspend fun restoreSession(): SpotifyImportSession =
    withContext(Dispatchers.IO) {
      val session = SpotifySessionManager.getSession(context)
      if (session == null || session.spDc.isBlank()) {
        return@withContext SpotifyImportSession()
      }

      val token = SpotifySessionManager.getValidAccessToken(context)
      if (token != null) {
        val updated = SpotifySessionManager.getSession(context)
        return@withContext SpotifyImportSession(
          isAuthenticated = true,
          accountName = updated?.accountName.orEmpty(),
          accountAvatarUrl = updated?.accountAvatarUrl,
        )
      } else {
        return@withContext SpotifyImportSession(
          isAuthenticated = false,
          accountName = session.accountName.orEmpty(),
          accountAvatarUrl = session.accountAvatarUrl,
        )
      }
    }

  suspend fun connectWithCookies(
    spDc: String,
    spKey: String,
  ): SpotifyImportSession =
    withContext(Dispatchers.IO) {
      val token = SpotifyAuth.fetchAccessToken(spDc = spDc, spKey = spKey).getOrThrow()
      Spotify.accessToken = token.accessToken

      val profile = runCatching { Spotify.me().getOrNull() }.getOrNull()
      val session = SpotifySession(
        spDc = spDc,
        spKey = spKey.ifBlank { null },
        accessToken = token.accessToken,
        expiresAt = token.accessTokenExpirationTimestampMs,
        accountName = profile?.displayName,
        accountAvatarUrl = profile?.images?.firstOrNull()?.url,
      )
      SpotifySessionManager.saveSession(context, session)

      SpotifyImportSession(
        isAuthenticated = true,
        accountName = session.accountName.orEmpty(),
        accountAvatarUrl = session.accountAvatarUrl,
      )
    }

  suspend fun logout() {
    withContext(Dispatchers.IO) {
      SpotifySessionManager.clearSession(context)
      runCatching { clearWebAuthSession(context) }.onFailure(::reportException)
    }
  }

  suspend fun loadSources(): List<SpotifyImportSource> =
    withContext(Dispatchers.IO) {
      ensureAuthenticated()
      runCatching { Spotify.me().getOrNull() }.getOrNull()?.let { user ->
        val currentSession = SpotifySessionManager.getSession(context)
        if (currentSession != null) {
          SpotifySessionManager.saveSession(
            context,
            currentSession.copy(
              accountName = user.displayName ?: currentSession.accountName,
              accountAvatarUrl = user.images.firstOrNull()?.url ?: currentSession.accountAvatarUrl,
            ),
          )
        }
      }

      val likedSongs = spotifyCallWithTokenRetry {
        Spotify.likedSongs(limit = 1, offset = 0).getOrThrow()
      }
      val playlists = fetchAllPlaylists()

      buildList {
        add(
          SpotifyImportSource.LikedSongs(
            title = context.getString(R.string.spotify_liked_songs),
            trackCount = likedSongs.total,
          ),
        )
        playlists.forEach { playlist ->
          if (playlist.id.isNotBlank()) {
            add(SpotifyImportSource.Playlist(playlist))
          }
        }
      }
    }

  suspend fun addPlaylistByUrl(url: String): SpotifyImportSource.Playlist =
    withContext(Dispatchers.IO) {
      val playlistId =
        parsePlaylistId(url)
          ?: throw IllegalArgumentException(
            context.getString(R.string.spotify_invalid_playlist_link)
          )
      ensureAuthenticated()

      val playlist = spotifyCallWithTokenRetry { Spotify.playlist(playlistId).getOrThrow() }

      val resolved =
        if (playlist.tracks?.total != null) {
          playlist
        } else {
          playlistTrackCount(playlist.id)?.let { count ->
            playlist.copy(tracks = SpotifyPlaylistTracksRef(total = count))
          } ?: playlist
        }

      SpotifyImportSource.Playlist(resolved)
    }

  suspend fun importSources(
    sources: List<SpotifyImportSource>,
    onProgress: (SpotifyImportProgressUi) -> Unit,
  ): SpotifyImportSummaryUi =
    withContext(Dispatchers.IO) {
      ensureAuthenticated()
      val summaries = ArrayList<SpotifyImportSourceSummaryUi>(sources.size)

      sources.forEachIndexed { sourceIndex, source ->
        onProgress(
          SpotifyImportProgressUi(
            sourceTitle = source.title,
            completedSources = sourceIndex,
            totalSources = sources.size,
            matchedTracks = 0,
            totalTracks = source.trackCount ?: 0,
            percent = progressPercent(sourceIndex, sources.size, 0, source.trackCount ?: 0),
          ),
        )

        val tracks = fetchAllTracks(source)
        if (tracks.isEmpty()) {
          mirrorPlaylist(source, emptyList())
          summaries +=
            SpotifyImportSourceSummaryUi(
              title = source.title,
              totalTracks = 0,
              importedTracks = 0,
              failedTracks = 0,
            )
          onProgress(
            SpotifyImportProgressUi(
              sourceTitle = source.title,
              completedSources = sourceIndex + 1,
              totalSources = sources.size,
              matchedTracks = 0,
              totalTracks = 0,
              percent = progressPercent(sourceIndex + 1, sources.size, 0, 0),
            ),
          )
          return@forEachIndexed
        }

        val matched =
          matchTracks(
            sourceIndex = sourceIndex,
            sourceCount = sources.size,
            sourceTitle = source.title,
            tracks = tracks,
            onProgress = onProgress,
          )

        mirrorPlaylist(source, matched.map { it.metadata })
        summaries +=
          SpotifyImportSourceSummaryUi(
            title = source.title,
            totalTracks = tracks.size,
            importedTracks = matched.size,
            failedTracks = tracks.size - matched.size,
          )
        onProgress(
          SpotifyImportProgressUi(
            sourceTitle = source.title,
            completedSources = sourceIndex + 1,
            totalSources = sources.size,
            matchedTracks = matched.size,
            totalTracks = tracks.size,
            percent = progressPercent(sourceIndex + 1, sources.size, 0, 0),
          ),
        )
      }

      SpotifyImportSummaryUi(summaries)
    }

  suspend fun syncPlaylistFast(localPlaylistId: String) =
    withContext(Dispatchers.IO) {
      ensureAuthenticated()

      val source =
        if (localPlaylistId == "SPOTIFY_LIKED_SONGS") {
          SpotifyImportSource.LikedSongs("Liked Songs", 0)
        } else if (localPlaylistId.startsWith("SPOTIFY_PLAYLIST_")) {
          val spotifyId = localPlaylistId.removePrefix("SPOTIFY_PLAYLIST_")
          val playlist = spotifyCallWithTokenRetry { Spotify.playlist(spotifyId).getOrThrow() }
          SpotifyImportSource.Playlist(playlist)
        } else {
          return@withContext
        }

      val remoteTracks = fetchAllTracks(source)
      timber.log.Timber.d("SyncPlaylist: Fetched ${remoteTracks.size} tracks from Spotify")
      val existingSongs = database.playlistSongs(localPlaylistId).first()

      val finalTracks = ArrayList<MediaMetadata>()

      for ((index, track) in remoteTracks.withIndex()) {
        val dbMatch =
          if (track.id.isNotBlank()) database.getSpotifyTrackMatch(track.id) else null
        val existing =
          (dbMatch?.let { match -> existingSongs.find { it.song.id == match.videoId } })
            ?: existingSongs.find {
              SpotifyMapper.matchScore(
                spotifyTitle = track.name,
                spotifyArtist = track.artists.joinToString(" ") { it.name },
                spotifyDurationMs = track.durationMs,
                candidateTitle = it.song.song.title,
                candidateArtist = it.song.artists.joinToString(" ") { it.name },
                candidateDurationSec = it.song.song.duration
              ) >= 0.80
            }

        if (existing != null) {
          finalTracks.add(existing.song.toMediaMetadata())
        } else {
          timber.log.Timber.d("SyncPlaylist: Searching for new track ${track.name}")
          val matched = matchTrack(track, index)
          if (matched != null) {
            timber.log.Timber.d("SyncPlaylist: Found match for ${track.name}")
            finalTracks.add(matched.metadata)
          } else {
            timber.log.Timber.e("SyncPlaylist: Failed to find match for ${track.name}")
          }
        }
      }

      timber.log.Timber.d("SyncPlaylist: Final tracks count: ${finalTracks.size}")
      mirrorPlaylist(source, finalTracks)
    }

  private suspend fun ensureAuthenticated() {
    val token = SpotifySessionManager.getValidAccessToken(context)
    if (token.isNullOrBlank()) {
      throw IllegalStateException(context.getString(R.string.spotify_not_connected))
    }
    Spotify.accessToken = token
  }

  private suspend fun fetchAllPlaylists(): List<SpotifyPlaylist> {
    val playlists = ArrayList<SpotifyPlaylist>()
    var offset = 0
    val limit = 50

    while (true) {
      val page = spotifyCallWithTokenRetry {
        Spotify.myPlaylists(limit = limit, offset = offset).getOrThrow()
      }
      if (page.items.isEmpty()) break
      playlists += enrichPlaylistTrackCounts(page.items)
      offset += page.items.size
      if (offset >= page.total || page.items.size < limit) break
    }

    return playlists
  }

  private suspend fun enrichPlaylistTrackCounts(
    playlists: List<SpotifyPlaylist>
  ): List<SpotifyPlaylist> = coroutineScope {
    val semaphore = Semaphore(MAX_CONCURRENT_SPOTIFY_COUNT_REQUESTS)
    playlists
      .map { playlist ->
        async {
          if (playlist.tracks?.total != null) {
            playlist
          } else {
            semaphore.withPermit {
              playlistTrackCount(playlist.id)?.let { count ->
                playlist.copy(tracks = SpotifyPlaylistTracksRef(total = count))
              } ?: playlist
            }
          }
        }
      }
      .awaitAll()
  }

  private suspend fun playlistTrackCount(playlistId: String): Int? =
    try {
      spotifyCallWithTokenRetry {
          Spotify.playlistTracks(
              playlistId = playlistId,
              limit = 1,
              offset = 0,
            )
            .getOrThrow()
        }
        .total
    } catch (error: CancellationException) {
      throw error
    } catch (error: Throwable) {
      reportException(error)
      null
    }

  private suspend fun fetchAllTracks(source: SpotifyImportSource): List<SpotifyTrack> {
    val tracks = ArrayList<SpotifyTrack>()
    var offset = 0
    val limit = 50

    while (true) {
      val page =
        when (source) {
          is SpotifyImportSource.LikedSongs -> {
            val paging = spotifyCallWithTokenRetry {
              Spotify.likedSongs(limit = limit, offset = offset).getOrThrow()
            }
            SpotifyTrackPage(
              items = paging.items.map { it.track },
              total = paging.total,
            )
          }
          is SpotifyImportSource.Playlist -> {
            val paging = spotifyCallWithTokenRetry {
              Spotify.playlistTracks(
                  playlistId = source.spotifyId,
                  limit = limit,
                  offset = offset,
                )
                .getOrThrow()
            }
            SpotifyTrackPage(
              items = paging.items.mapNotNull { it.track },
              total = paging.total,
            )
          }
        }

      if (page.items.isEmpty()) break
      tracks += page.items.filter { it.name.isNotBlank() }
      offset += page.items.size
      if (offset >= page.total || page.items.size < limit) break
    }

    return tracks
  }

  /**
   * Extracts a Spotify playlist id from any of the forms a user might paste:
   * - a share URL: https://open.spotify.com/playlist/{id}?si=...
   * - a localized URL: https://open.spotify.com/intl-de/playlist/{id}
   * - a URI: spotify:playlist:{id}
   * - a bare base62 id Returns null when the input is not a recognizable playlist reference.
   */
  private fun parsePlaylistId(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    PLAYLIST_REFERENCE_REGEX.find(trimmed)?.let {
      return it.groupValues[1]
    }
    if (trimmed.matches(BARE_ID_REGEX)) return trimmed
    return null
  }

  private suspend fun <T> spotifyCallWithTokenRetry(block: suspend () -> T): T =
    runCatching { block() }
      .getOrElse { error ->
        if ((error as? Spotify.SpotifyException)?.statusCode != 401) {
          throw error
        }
        ensureAuthenticated()
        block()
      }

  private suspend fun matchTracks(
    sourceIndex: Int,
    sourceCount: Int,
    sourceTitle: String,
    tracks: List<SpotifyTrack>,
    onProgress: (SpotifyImportProgressUi) -> Unit,
  ): List<MatchedTrack> = coroutineScope {
    val semaphore = Semaphore(MAX_CONCURRENT_MATCHES)
    val completed = AtomicInteger(0)

    tracks
      .mapIndexed { index, track ->
        async {
          semaphore.withPermit {
            val matched =
              try {
                matchTrack(track, index)
              } catch (error: CancellationException) {
                throw error
              } catch (error: Throwable) {
                reportException(error)
                null
              }
            val completedCount = completed.incrementAndGet()
            onProgress(
              SpotifyImportProgressUi(
                sourceTitle = sourceTitle,
                completedSources = sourceIndex,
                totalSources = sourceCount,
                matchedTracks = completedCount,
                totalTracks = tracks.size,
                percent = progressPercent(sourceIndex, sourceCount, completedCount, tracks.size),
              ),
            )
            matched
          }
        }
      }
      .awaitAll()
      .filterNotNull()
      .sortedBy { it.index }
  }

  private suspend fun matchTrack(
    track: SpotifyTrack,
    index: Int,
  ): MatchedTrack? {
    val cacheKey =
      track.id.takeIf { it.isNotBlank() }
        ?: "${track.name.lowercase()}|${track.artists.firstOrNull()?.name?.lowercase().orEmpty()}"
    sessionMatchCache[cacheKey]?.let { cached ->
      return MatchedTrack(index = index, metadata = cached)
    }

    if (track.id.isNotBlank()) {
      database.getSpotifyTrackMatch(track.id)?.let { dbMatch ->
        val existingSong = database.song(dbMatch.videoId).firstOrNull()
        val metadata =
          existingSong?.toMediaMetadata()
            ?: MediaMetadata(
              id = dbMatch.videoId,
              title = dbMatch.matchedTitle,
              artists =
                dbMatch.matchedArtist
                  .split(", ")
                  .filter { it.isNotBlank() }
                  .map { MediaMetadata.Artist(id = null, name = it) },
              duration = (track.durationMs / 1000).coerceAtLeast(0),
              thumbnailUrl = SpotifyMapper.getTrackThumbnail(track),
              explicit = track.explicit,
            )
        sessionMatchCache.putIfAbsent(cacheKey, metadata)
        return MatchedTrack(index = index, metadata = metadata)
      }
    }

    val isrcBest =
      SpotifyMapper.buildIsrcQuery(track)?.let { isrcQuery ->
        delay(SEARCH_THROTTLE_MS)
        val isrcResult =
          YouTube.search(
              query = isrcQuery,
              filter = YouTube.SearchFilter.FILTER_SONG,
            )
            .getOrElse { error ->
              if (error is CancellationException) throw error
              null
            }
        val isrcCandidates = isrcResult?.items?.filterIsInstance<SongItem>().orEmpty().distinctBy { it.id }
        mapperMutex.withLock { SpotifyMapper.selectBestMatch(isrcCandidates, track) }
      }

    val best =
      isrcBest
        ?: run {
          delay(SEARCH_THROTTLE_MS)
          val searchResult =
            YouTube.search(
                query = SpotifyMapper.buildSearchQuery(track),
                filter = YouTube.SearchFilter.FILTER_SONG,
              )
              .getOrElse { error ->
                if (error is CancellationException) {
                  throw error
                }
                return null
              }
          val candidates = searchResult.items.filterIsInstance<SongItem>().distinctBy { it.id }
          mapperMutex.withLock { SpotifyMapper.selectBestMatch(candidates, track) }
        }
        ?: return null

    val metadata = best.toMediaMetadata()
    if (track.id.isNotBlank()) {
      database.upsertSpotifyTrackMatch(
        SpotifyTrackMatchEntity(
          spotifyTrackId = track.id,
          videoId = best.id,
          matchedTitle = best.title,
          matchedArtist = best.artists.joinToString(", ") { it.name },
          isUserVerified = false,
        )
      )
    }
    sessionMatchCache.putIfAbsent(cacheKey, metadata)
    return MatchedTrack(index = index, metadata = metadata)
  }

  private suspend fun mirrorPlaylist(
    source: SpotifyImportSource,
    tracks: List<MediaMetadata>,
  ) {
    database.withTransaction {
      val existing = getPlaylistById(source.localPlaylistId)
      val now = LocalDateTime.now()
      val entity =
        existing
          ?.playlist
          ?.copy(
            name = source.title,
            bookmarkedAt = existing.playlist.bookmarkedAt ?: now,
            lastUpdateTime = now,
            thumbnailUrl = source.thumbnailUrl,
            isEditable = true,
          )
          ?: PlaylistEntity(
            id = source.localPlaylistId,
            name = source.title,
            bookmarkedAt = now,
            lastUpdateTime = now,
            thumbnailUrl = source.thumbnailUrl,
            isEditable = true,
          )

      if (existing == null) {
        insert(entity)
      } else {
        update(entity)
      }

      tracks.forEach { metadata -> insert(metadata) }

      clearPlaylist(source.localPlaylistId)
      tracks.forEachIndexed { index, metadata ->
        insert(
          PlaylistSongMap(
            playlistId = source.localPlaylistId,
            songId = metadata.id,
            position = index,
            setVideoId = metadata.setVideoId,
          ),
        )
      }
      update(entity.copy(lastUpdateTime = now))
    }
  }

  private fun progressPercent(
    completedSources: Int,
    totalSources: Int,
    completedTracks: Int,
    totalTracks: Int,
  ): Int {
    if (totalSources <= 0) return 0
    val sourceProgress =
      if (totalTracks <= 0) {
        0f
      } else {
        completedTracks.toFloat() / totalTracks.toFloat()
      }
    return (((completedSources + sourceProgress) / totalSources.toFloat()) * 100f)
      .roundToInt()
      .coerceIn(0, 100)
  }

  private data class SpotifyTrackPage(
    val items: List<SpotifyTrack>,
    val total: Int,
  )

  private data class MatchedTrack(
    val index: Int,
    val metadata: MediaMetadata,
  )

  private val sessionMatchCache = ConcurrentHashMap<String, MediaMetadata>()

  companion object {
    private const val MAX_CONCURRENT_MATCHES = 2
    private const val SEARCH_THROTTLE_MS = 150L
    private const val MAX_CONCURRENT_SPOTIFY_COUNT_REQUESTS = 4
    private const val TOKEN_EXPIRY_GRACE_MS = 60_000L
    private val PLAYLIST_REFERENCE_REGEX = Regex("""playlist[/:]([A-Za-z0-9]+)""")
    private val BARE_ID_REGEX = Regex("""[A-Za-z0-9]{16,}""")
  }
}

data class SpotifyImportSession(
  val isAuthenticated: Boolean = false,
  val accountName: String = "",
  val accountAvatarUrl: String? = null,
)

sealed interface SpotifyImportSource {
  val id: String
  val title: String
  val subtitle: String
  val thumbnailUrl: String?
  val trackCount: Int?
  val localPlaylistId: String
  val type: SpotifyImportSourceType

  data class Playlist(
    val playlist: SpotifyPlaylist,
  ) : SpotifyImportSource {
    val spotifyId: String = playlist.id
    override val id: String = "playlist:${playlist.id}"
    override val title: String = playlist.name
    override val subtitle: String = playlist.owner?.displayName.orEmpty()
    override val thumbnailUrl: String? = SpotifyMapper.getPlaylistThumbnail(playlist)
    override val trackCount: Int? = playlist.tracks?.total
    override val localPlaylistId: String = "SPOTIFY_PLAYLIST_${playlist.id}"
    override val type: SpotifyImportSourceType = SpotifyImportSourceType.PLAYLIST
  }

  data class LikedSongs(
    override val title: String,
    override val trackCount: Int,
  ) : SpotifyImportSource {
    override val id: String = "liked_songs"
    override val subtitle: String = ""
    override val thumbnailUrl: String? = null
    override val localPlaylistId: String = "SPOTIFY_LIKED_SONGS"
    override val type: SpotifyImportSourceType = SpotifyImportSourceType.LIKED_SONGS
  }
}
