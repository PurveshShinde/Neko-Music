@file:OptIn(ExperimentalCoroutinesApi::class)

package neko.music.app.viewmodels

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.innertube.YouTube
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.filterExplicit as filterYtExplicit
import com.music.innertube.models.filterVideoSongs as filterYtVideoSongs
import com.music.innertube.models.filterYoutubeShorts as filterYtShorts
import com.music.innertube.pages.HomePage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import neko.music.app.R
import neko.music.app.constants.AlbumFilter
import neko.music.app.constants.AlbumFilterKey
import neko.music.app.constants.AlbumSortDescendingKey
import neko.music.app.constants.AlbumSortType
import neko.music.app.constants.AlbumSortTypeKey
import neko.music.app.constants.AlbumViewTypeKey
import neko.music.app.constants.ArtistFilter
import neko.music.app.constants.ArtistFilterKey
import neko.music.app.constants.ArtistSongSortDescendingKey
import neko.music.app.constants.ArtistSongSortType
import neko.music.app.constants.ArtistSongSortTypeKey
import neko.music.app.constants.ArtistSortDescendingKey
import neko.music.app.constants.ArtistSortType
import neko.music.app.constants.ArtistSortTypeKey
import neko.music.app.constants.ChipSortTypeKey
import neko.music.app.constants.ExportedSongIdsKey
import neko.music.app.constants.GridItemSize
import neko.music.app.constants.GridItemsSizeKey
import neko.music.app.constants.HideExplicitKey
import neko.music.app.constants.HideVideoSongsKey
import neko.music.app.constants.HideYoutubeShortsKey
import neko.music.app.constants.LibraryFilter
import neko.music.app.constants.LibraryViewType
import neko.music.app.constants.MixSortDescendingKey
import neko.music.app.constants.MixSortType
import neko.music.app.constants.MixSortTypeKey
import neko.music.app.constants.PlaylistSortDescendingKey
import neko.music.app.constants.PlaylistSortType
import neko.music.app.constants.PlaylistSortTypeKey
import neko.music.app.constants.ShowBottomPlaylistKey
import neko.music.app.constants.ShowCachedPlaylistKey
import neko.music.app.constants.ShowDownloadedPlaylistKey
import neko.music.app.constants.ShowExportedPlaylistKey
import neko.music.app.constants.ShowLikedPlaylistKey
import neko.music.app.constants.ShowTopPlaylistKey
import neko.music.app.constants.SongFilter
import neko.music.app.constants.SongFilterKey
import neko.music.app.constants.SongSortDescendingKey
import neko.music.app.constants.SongSortType
import neko.music.app.constants.SongSortTypeKey
import neko.music.app.constants.TopSize
import neko.music.app.constants.YtmSyncKey
import neko.music.app.db.MusicDatabase
import neko.music.app.extensions.filterExplicit
import neko.music.app.extensions.filterExplicitAlbums
import neko.music.app.extensions.filterVideoSongs
import neko.music.app.extensions.filterYoutubeShorts
import neko.music.app.extensions.toEnum
import neko.music.app.playback.DownloadUtil
import neko.music.app.utils.EpisodeDates
import neko.music.app.utils.PodcastProgress
import neko.music.app.utils.PodcastShowStore
import neko.music.app.utils.SyncUtils
import neko.music.app.utils.dataStore
import neko.music.app.utils.get
import neko.music.app.utils.reportException
import java.time.Duration
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class LibrarySongsViewModel
@Inject
constructor(
  @ApplicationContext context: Context,
  database: MusicDatabase,
  downloadUtil: DownloadUtil,
  private val syncUtils: SyncUtils,
) : ViewModel() {
  val allSongs =
    context.dataStore.data
      .map {
        Triple(
          Triple(
            (try {
                it[SongFilterKey]
              } catch (e: Exception) {
                null
              })
              .toEnum(SongFilter.LIKED),
            (try {
                it[SongSortTypeKey]
              } catch (e: Exception) {
                null
              })
              .toEnum(SongSortType.CREATE_DATE),
            ((try {
              it[SongSortDescendingKey]
            } catch (e: Exception) {
              null
            }) ?: true),
          ),
          (try {
            it[ExportedSongIdsKey]
          } catch (e: Exception) {
            null
          }) ?: "",
          Pair(
            (try {
              it[HideExplicitKey]
            } catch (e: Exception) {
              null
            }) ?: false,
            (try {
              it[HideVideoSongsKey]
            } catch (e: Exception) {
              null
            }) ?: false
          )
        )
      }
      .distinctUntilChanged()
      .flatMapLatest { (filterSort, exportedSongIds, hideConfig) ->
        val (filter, sortType, descending) = filterSort
        val (hideExplicit, hideVideoSongs) = hideConfig
        when (filter) {
          SongFilter.LIBRARY ->
            database.songs(sortType, descending).map {
              it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
            }
          SongFilter.LIKED ->
            database.likedSongs(sortType, descending).map {
              it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
            }
          SongFilter.DOWNLOADED ->
            database.downloadedSongs(sortType, descending).map {
              it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
            }
          SongFilter.UPLOADED ->
            database.uploadedSongs(sortType, descending).map {
              it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
            }
          SongFilter.EXPORTED -> {
            val ids = exportedSongIds.split(",").filter { it.isNotBlank() }
            database.getSongsByIdsFlow(ids).map {
              it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
            }
          }
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  fun syncLikedSongs() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncLikedSongs() }
  }

  fun syncLibrarySongs() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncLibrarySongs() }
  }

  fun syncUploadedSongs() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncUploadedSongs() }
  }
}

@HiltViewModel
class LibraryArtistsViewModel
@Inject
constructor(
  @ApplicationContext context: Context,
  database: MusicDatabase,
  private val syncUtils: SyncUtils,
) : ViewModel() {
  val allArtists =
    context.dataStore.data
      .map {
        Triple(
          (try {
              it[ArtistFilterKey]
            } catch (e: Exception) {
              null
            })
            .toEnum(ArtistFilter.LIKED),
          (try {
              it[ArtistSortTypeKey]
            } catch (e: Exception) {
              null
            })
            .toEnum(ArtistSortType.CREATE_DATE),
          (try {
            it[ArtistSortDescendingKey]
          } catch (e: Exception) {
            null
          }) ?: true,
        )
      }
      .distinctUntilChanged()
      .flatMapLatest { (filter, sortType, descending) ->
        when (filter) {
          ArtistFilter.LIKED -> database.artistsBookmarked(sortType, descending)
          ArtistFilter.LIBRARY -> database.artists(sortType, descending)
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  fun sync() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncArtistsSubscriptions() }
  }

  init {
    viewModelScope.launch(Dispatchers.IO) {
      allArtists.collect { artists ->
        artists
          .map { it.artist }
          .filter {
            !it.isLocal &&
              !it.id.startsWith("LOCAL_ARTIST_") &&
              (it.thumbnailUrl == null ||
                Duration.between(it.lastUpdateTime, LocalDateTime.now()) > Duration.ofDays(10))
          }
          .forEach { artist ->
            YouTube.artist(artist.id).onSuccess { artistPage ->
              database.query { update(artist, artistPage) }
            }
          }
      }
    }
  }
}

@HiltViewModel
class LibraryAlbumsViewModel
@Inject
constructor(
  @ApplicationContext context: Context,
  database: MusicDatabase,
  private val syncUtils: SyncUtils,
) : ViewModel() {
  val allAlbums =
    context.dataStore.data
      .map {
        Pair(
          Triple(
            (try {
                it[AlbumFilterKey]
              } catch (e: Exception) {
                null
              })
              .toEnum(AlbumFilter.LIKED),
            (try {
                it[AlbumSortTypeKey]
              } catch (e: Exception) {
                null
              })
              .toEnum(AlbumSortType.CREATE_DATE),
            (try {
              it[AlbumSortDescendingKey]
            } catch (e: Exception) {
              null
            }) ?: true,
          ),
          (try {
            it[HideExplicitKey]
          } catch (e: Exception) {
            null
          }) ?: false
        )
      }
      .distinctUntilChanged()
      .flatMapLatest { (filterSort, hideExplicit) ->
        val (filter, sortType, descending) = filterSort
        when (filter) {
          AlbumFilter.LIKED ->
            database.albumsLiked(sortType, descending).map { it.filterExplicitAlbums(hideExplicit) }
          AlbumFilter.LIBRARY ->
            database.albums(sortType, descending).map { it.filterExplicitAlbums(hideExplicit) }
          AlbumFilter.UPLOADED ->
            database.albumsUploaded(sortType, descending).map {
              it.filterExplicitAlbums(hideExplicit)
            }
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  fun sync() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncLikedAlbums() }
  }

  init {
    viewModelScope.launch(Dispatchers.IO) {
      allAlbums.collect { albums ->
        albums
          .filter {
            !it.album.isLocal && !it.id.startsWith("LOCAL_ALBUM_") && it.album.songCount == 0
          }
          .forEach { album ->
            YouTube.album(album.id)
              .onSuccess { albumPage ->
                database.query { update(album.album, albumPage, album.artists) }
              }
              .onFailure {
                reportException(it)
                if (it.message?.contains("NOT_FOUND") == true) {
                  database.query { delete(album.album) }
                }
              }
          }
      }
    }
  }
}

@HiltViewModel
class LibraryPlaylistsViewModel
@Inject
constructor(
  @ApplicationContext context: Context,
  database: MusicDatabase,
  private val syncUtils: SyncUtils,
) : ViewModel() {
  val allPlaylists =
    context.dataStore.data
      .map {
        Triple(
          (try {
              it[PlaylistSortTypeKey]
            } catch (e: Exception) {
              null
            })
            .toEnum(PlaylistSortType.CREATE_DATE),
          (try {
            it[PlaylistSortDescendingKey]
          } catch (e: Exception) {
            null
          }) ?: true,
          (try {
            it[HideYoutubeShortsKey]
          } catch (e: Exception) {
            null
          }) ?: false
        )
      }
      .distinctUntilChanged()
      .flatMapLatest { (sortType, descending, hideYoutubeShorts) ->
        database.playlists(sortType, descending).map { it.filterYoutubeShorts(hideYoutubeShorts) }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  fun sync() {
    viewModelScope.launch(Dispatchers.IO) { syncUtils.syncSavedPlaylists() }
  }

  val topValue =
    context.dataStore.data
      .map {
        (try {
          it[TopSize]
        } catch (e: Exception) {
          null
        }) ?: "50"
      }
      .distinctUntilChanged()
}

/**
 * Followed podcast shows (saved playlists known as shows, see [PodcastShowStore]) and their
 * latest episodes, for the Library's Podcast tab and the Home Podcast chip.
 */
@HiltViewModel
class PodcastsViewModel
@Inject
constructor(
  @ApplicationContext private val context: Context,
  database: MusicDatabase,
  podcastShows: PodcastShowStore,
) : ViewModel() {
  private val followed =
    combine(database.playlists(PlaylistSortType.NAME, false), podcastShows.ids) { playlists, ids ->
      playlists.filter { it.playlist.browseId in ids && it.playlist.bookmarkedAt != null }
    }

  val podcasts = followed.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  /** Latest episodes of the first [MAX_SHOWS] followed or recently listened shows, newest first. */
  val newEpisodes = MutableStateFlow<List<SongItem>>(emptyList())
  private var newEpisodesFor: Set<String>? = null
  private var newEpisodesAtMs = 0L

  val podcastPage = MutableStateFlow<HomePage?>(null)
  val isLoading = MutableStateFlow(false)
  val isLoadingMore = MutableStateFlow(false)
  private var recommendationsAtMs = 0L

  data class PodcastListeningPatterns(
    val totalListenedMs: Long = 0L,
    val completedCount: Int = 0,
    val topShowIds: List<String> = emptyList(),
    val topShowNames: Map<String, String> = emptyMap(),
    val recentShowIds: List<String> = emptyList(),
  )

  val listeningPatterns =
    neko.music.app.utils.PodcastProgress.entries
      .map { entries ->
        val values = entries.values
        val totalListened = values.sumOf { it.listenedDurationMs }
        val completed = values.count { it.finished }
        val showScores = mutableMapOf<String, Double>()
        val showNames = mutableMapOf<String, String>()
        values.forEach { ep ->
          val showId = ep.showBrowseId ?: return@forEach
          ep.show?.let { showNames[showId] = it }
          val freq = (ep.playCount.coerceAtLeast(1)).toDouble()
          val completion = if (ep.finished) 1.5 else (ep.fraction ?: 0f).toDouble()
          showScores[showId] = (showScores[showId] ?: 0.0) + freq + completion
        }
        val topShows = showScores.entries.sortedByDescending { it.value }.map { it.key }
        val recentShows =
          values
            .filter { it.showBrowseId != null }
            .sortedByDescending { it.updatedAt }
            .mapNotNull { it.showBrowseId }
            .distinct()
        PodcastListeningPatterns(
          totalListenedMs = totalListened,
          completedCount = completed,
          topShowIds = topShows,
          topShowNames = showNames,
          recentShowIds = recentShows,
        )
      }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.Lazily, PodcastListeningPatterns())

  private data class FeedbackState(
    val likedIds: Set<String> = emptySet(),
    val likedCreatorIds: Set<String> = emptySet(),
    val notInterestedIds: Set<String> = emptySet(),
    val blockedCreatorIds: Set<String> = emptySet(),
  )

  private val feedbackState =
    combine(
      neko.music.app.utils.PodcastPersonalizationStore.likedIds,
      neko.music.app.utils.PodcastPersonalizationStore.likedCreatorIds,
      neko.music.app.utils.PodcastPersonalizationStore.notInterestedIds,
      neko.music.app.utils.PodcastPersonalizationStore.blockedCreatorIds,
    ) { liked, likedCreators, notInterested, blocked ->
      FeedbackState(liked, likedCreators, notInterested, blocked)
    }

  val madeForYouItems =
    combine(
      podcastPage,
      followed,
      neko.music.app.utils.PodcastProgress.entries,
      feedbackState,
    ) { page, followedShows, progressMap, feedback ->
      val followedIds = followedShows.mapNotNull { it.playlist.browseId }.toSet()
      val recentShowIds =
        progressMap.values.sortedByDescending { it.updatedAt }.mapNotNull { it.showBrowseId }.toSet()
      val allItems = page?.sections?.flatMap { it.items }.orEmpty().distinctBy { it.id }
      allItems
        .filterNot { item ->
          item.id in feedback.notInterestedIds || isCreatorBlocked(item, feedback.blockedCreatorIds)
        }
        .sortedByDescending { item ->
          var score = 0.0
          val progress = progressMap[item.id]
          if (item.id in feedback.likedIds) score += 3.0
          if (isCreatorLiked(item, feedback.likedCreatorIds)) score += 4.0
          if (item.id in followedIds) score += 3.0
          val artistIds = itemArtistIds(item)
          if (artistIds.any { it in followedIds }) score += 3.0
          if (artistIds.any { it in recentShowIds }) score += 2.5
          if (progress?.finished == true) score -= 5.0
          score
        }
        .take(15)
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  val becauseYouListenToSections =
    combine(
      podcastPage,
      listeningPatterns,
      feedbackState,
    ) { page, patterns, feedback ->
      val sections = page?.sections.orEmpty()
      if (sections.isEmpty() || patterns.topShowIds.isEmpty()) return@combine emptyList()
      val usedIds = mutableSetOf<String>()
      patterns.topShowIds.take(3).mapNotNull { showId ->
        val showName = patterns.topShowNames[showId] ?: return@mapNotNull null
        val matchingItems =
          sections
            .flatMap { it.items }
            .filter { item ->
              item.id !in feedback.notInterestedIds &&
                item.id !in usedIds &&
                !isCreatorBlocked(item, feedback.blockedCreatorIds) &&
                (itemArtistIds(item).contains(showId) ||
                  item.title.contains(showName, ignoreCase = true))
            }
            .distinctBy { it.id }
            .take(10)
        if (matchingItems.isEmpty()) return@mapNotNull null
        usedIds.addAll(matchingItems.map { it.id })
        HomePage.Section(
          title = "Because you listen to $showName",
          label = null,
          thumbnail = null,
          endpoint = null,
          items = matchingItems,
        )
      }
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  val topCategories =
    combine(
      podcastPage,
      followed,
      listeningPatterns,
      feedbackState,
      neko.music.app.utils.PodcastPersonalizationStore.pinnedCategories,
    ) { page, followedShows, patterns, feedback, pinned ->
      val followedIds = followedShows.mapNotNull { it.playlist.browseId }.toSet()
      val engagedIds = followedIds + patterns.topShowIds.toSet()
      val sections = page?.sections.orEmpty().filter { it.title.isNotBlank() }
      sections
        .sortedByDescending { section ->
          var score = 0
          if (section.title in pinned) score += 1000
          score +=
            section.items.count { item ->
              itemArtistIds(item).any { it in engagedIds } ||
                isCreatorLiked(item, feedback.likedCreatorIds)
            }
          score
        }
        .map { it.title }
        .distinct()
        .take(8)
    }
      .flowOn(Dispatchers.Default)
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  private fun itemArtistIds(item: com.music.innertube.models.YTItem): List<String> =
    when (item) {
      is SongItem -> item.artists.mapNotNull { it.id }
      is com.music.innertube.models.AlbumItem -> item.artists?.mapNotNull { it.id }.orEmpty()
      is PlaylistItem -> listOfNotNull(item.author?.id, item.id)
      is com.music.innertube.models.ArtistItem -> listOf(item.id)
    }

  private fun isCreatorBlocked(item: com.music.innertube.models.YTItem, blocked: Set<String>): Boolean {
    if (blocked.isEmpty()) return false
    val ids = itemArtistIds(item)
    if (ids.any { it in blocked }) return true
    val names =
      when (item) {
        is SongItem -> item.artists.map { it.name }
        is com.music.innertube.models.AlbumItem -> item.artists?.map { it.name }.orEmpty()
        is PlaylistItem -> listOfNotNull(item.author?.name)
        is com.music.innertube.models.ArtistItem -> listOf(item.title)
      }
    return names.any { it in blocked }
  }

  private fun isCreatorLiked(item: com.music.innertube.models.YTItem, likedCreators: Set<String>): Boolean {
    if (likedCreators.isEmpty()) return false
    val ids = itemArtistIds(item)
    if (ids.any { it in likedCreators }) return true
    val names =
      when (item) {
        is SongItem -> item.artists.map { it.name }
        is com.music.innertube.models.AlbumItem -> item.artists?.map { it.name }.orEmpty()
        is PlaylistItem -> listOfNotNull(item.author?.name)
        is com.music.innertube.models.ArtistItem -> listOf(item.title)
      }
    return names.any { it in likedCreators }
  }

  fun loadNewEpisodes(forceRefresh: Boolean = false) {
    viewModelScope.launch(Dispatchers.IO) {
      val followedIds = followed.first().mapNotNull { it.playlist.browseId }
      val recentIds = listeningPatterns.value.recentShowIds
      val showIds =
        (followedIds + recentIds)
          .filter { it.isNotBlank() }
          .distinct()
          .take(MAX_SHOWS)
          .toSet()
      val now = System.currentTimeMillis()
      if (!forceRefresh && showIds == newEpisodesFor && now - newEpisodesAtMs < NEW_EPISODES_TTL_MS) {
        return@launch
      }
      val results =
        showIds
          .take(MAX_SHOWS)
          .map { id -> async { YouTube.podcast(id).getOrNull()?.songs?.take(PER_SHOW) } }
          .awaitAll()
      // Offline: keep the list for the same shows, and retry next time.
      if (showIds.isNotEmpty() && results.all { it == null } && showIds == newEpisodesFor) {
        return@launch
      }
      newEpisodes.value =
        results
          .filterNotNull()
          .flatten()
          .distinctBy { it.id }
          .sortedByDescending { EpisodeDates.parse(it.publishedText, now) ?: 0L }
          .take(MAX_EPISODES)
      if (results.none { it == null }) {
        newEpisodesFor = showIds
        newEpisodesAtMs = now
      }
    }
  }

  fun loadPodcastRecommendations(forceRefresh: Boolean = false) {
    val now = System.currentTimeMillis()
    if (
      !forceRefresh &&
        podcastPage.value != null &&
        now - recommendationsAtMs < NEW_EPISODES_TTL_MS
    ) {
      return
    }
    if (isLoading.value) return
    isLoading.value = true
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val chip =
          YouTube.home().getOrNull()?.chips?.firstOrNull {
            it.title.contains("podcast", ignoreCase = true)
          }
        val rawPage =
          if (chip != null) {
            YouTube.home(
                browseId = chip.endpoint?.browseId ?: "FEmusic_home",
                params = chip.endpoint?.params,
              )
              .getOrNull()
          } else {
            null
          }
        if (rawPage != null) {
          podcastPage.value =
            rawPage.copy(sections = filterPodcastSections(rawPage.sections))
          recommendationsAtMs = System.currentTimeMillis()
        }
      } catch (e: Exception) {
        reportException(e)
      } finally {
        isLoading.value = false
      }
    }
  }

  fun loadMoreRecommendations() {
    val continuation = podcastPage.value?.continuation ?: return
    if (isLoadingMore.value) return
    isLoadingMore.value = true
    viewModelScope.launch(Dispatchers.IO) {
      try {
        var currentContinuation: String? = continuation
        var hasNewItems = false
        while (currentContinuation != null && !hasNewItems) {
          val nextSections = YouTube.home(currentContinuation).getOrNull() ?: break
          currentContinuation = nextSections.continuation
          val filtered = filterPodcastSections(nextSections.sections)
          if (filtered.isNotEmpty()) {
            hasNewItems = true
          }
          val existing = podcastPage.value
          if (existing != null) {
            podcastPage.value =
              existing.copy(
                continuation = currentContinuation,
                sections = existing.sections + filtered,
              )
          }
        }
      } catch (e: Exception) {
        reportException(e)
      } finally {
        isLoadingMore.value = false
      }
    }
  }

  fun refresh() {
    loadNewEpisodes(forceRefresh = true)
    loadPodcastRecommendations(forceRefresh = true)
  }

  private fun filterPodcastSections(sections: List<HomePage.Section>): List<HomePage.Section> {
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)
    return PodcastProgress.withoutContinueShelf(
        sections,
        context.getString(R.string.continue_listening),
      )
      .mapNotNull { section ->
        val filteredItems =
          section.items
            .filter { (it is SongItem && it.isPodcastEpisode) || (it is PlaylistItem && it.isPodcast) }
            .filterYtExplicit(hideExplicit)
            .filterYtVideoSongs(hideVideoSongs)
            .filterYtShorts(hideYoutubeShorts)
        if (filteredItems.isEmpty()) null else section.copy(items = filteredItems)
      }
  }

  private companion object {
    const val MAX_SHOWS = 20
    const val PER_SHOW = 5
    const val MAX_EPISODES = 20
    const val NEW_EPISODES_TTL_MS = 30 * 60 * 1000L
  }
}

@HiltViewModel
class ArtistSongsViewModel
@Inject
constructor(
  @ApplicationContext context: Context,
  database: MusicDatabase,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val artistId = savedStateHandle.get<String>("artistId")!!
  val artist = database.artist(artistId).stateIn(viewModelScope, SharingStarted.Lazily, null)

  val songs =
    context.dataStore.data
      .map {
        Triple(
          (try {
              it[ArtistSongSortTypeKey]
            } catch (e: Exception) {
              null
            })
            .toEnum(ArtistSongSortType.CREATE_DATE) to
            ((try {
              it[ArtistSongSortDescendingKey]
            } catch (e: Exception) {
              null
            }) ?: true),
          (try {
            it[HideExplicitKey]
          } catch (e: Exception) {
            null
          }) ?: false,
          (try {
            it[HideVideoSongsKey]
          } catch (e: Exception) {
            null
          }) ?: false
        )
      }
      .distinctUntilChanged()
      .flatMapLatest { (sortDesc, hideExplicit, hideVideoSongs) ->
        val (sortType, descending) = sortDesc
        database.artistSongs(artistId, sortType, descending).map {
          it.filterExplicit(hideExplicit).filterVideoSongs(hideVideoSongs)
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
}

data class LibraryMixPreferences(
  val filterType: LibraryFilter = LibraryFilter.LIBRARY,
  val viewType: LibraryViewType = LibraryViewType.GRID,
  val sortType: MixSortType = MixSortType.CREATE_DATE,
  val sortDescending: Boolean = true,
  val gridItemSize: GridItemSize = GridItemSize.BIG,
  val showLiked: Boolean = true,
  val showDownloaded: Boolean = true,
  val showExported: Boolean = true,
  val showTop: Boolean = true,
  val showBottom: Boolean = true,
  val showCached: Boolean = true,
  val ytmSync: Boolean = true,
  val topSize: String = "50",
)

@HiltViewModel
class LibraryMixViewModel
@Inject
constructor(
  @ApplicationContext private val context: Context,
  database: MusicDatabase,
  private val syncUtils: SyncUtils,
  podcastShows: PodcastShowStore,
) : ViewModel() {
  private val _isRefreshing = MutableStateFlow(false)
  val isRefreshing = _isRefreshing.asStateFlow()

  val mixPreferences: StateFlow<LibraryMixPreferences> =
    context.dataStore.data
      .map { prefs ->
        LibraryMixPreferences(
          filterType = runCatching { prefs[ChipSortTypeKey] }.getOrNull().toEnum(LibraryFilter.LIBRARY),
          viewType = runCatching { prefs[AlbumViewTypeKey] }.getOrNull().toEnum(LibraryViewType.GRID),
          sortType = runCatching { prefs[MixSortTypeKey] }.getOrNull().toEnum(MixSortType.CREATE_DATE),
          sortDescending = runCatching { prefs[MixSortDescendingKey] }.getOrNull() ?: true,
          gridItemSize = runCatching { prefs[GridItemsSizeKey] }.getOrNull().toEnum(GridItemSize.BIG),
          showLiked = runCatching { prefs[ShowLikedPlaylistKey] }.getOrNull() ?: true,
          showDownloaded = runCatching { prefs[ShowDownloadedPlaylistKey] }.getOrNull() ?: true,
          showExported = runCatching { prefs[ShowExportedPlaylistKey] }.getOrNull() ?: true,
          showTop = runCatching { prefs[ShowTopPlaylistKey] }.getOrNull() ?: true,
          showBottom = runCatching { prefs[ShowBottomPlaylistKey] }.getOrNull() ?: true,
          showCached = runCatching { prefs[ShowCachedPlaylistKey] }.getOrNull() ?: true,
          ytmSync = runCatching { prefs[YtmSyncKey] }.getOrNull() ?: true,
          topSize = runCatching { prefs[TopSize] }.getOrNull() ?: "50",
        )
      }
      .distinctUntilChanged()
      .stateIn(viewModelScope, SharingStarted.Eagerly, LibraryMixPreferences())

  fun setFilterType(value: LibraryFilter) {
    viewModelScope.launch { context.dataStore.edit { it[ChipSortTypeKey] = value.name } }
  }

  fun setViewType(value: LibraryViewType) {
    viewModelScope.launch { context.dataStore.edit { it[AlbumViewTypeKey] = value.name } }
  }

  fun setSortType(value: MixSortType) {
    viewModelScope.launch { context.dataStore.edit { it[MixSortTypeKey] = value.name } }
  }

  fun setSortDescending(value: Boolean) {
    viewModelScope.launch { context.dataStore.edit { it[MixSortDescendingKey] = value } }
  }

  val syncAllLibrary = { viewModelScope.launch(Dispatchers.IO) { syncUtils.tryAutoSync() } }

  fun refresh() {
    viewModelScope.launch(Dispatchers.IO) {
      _isRefreshing.value = true
      syncUtils.performFullSyncSuspend()
      _isRefreshing.value = false
    }
  }

  val topValue =
    context.dataStore.data
      .map {
        (try {
          it[TopSize]
        } catch (e: Exception) {
          null
        }) ?: "50"
      }
      .distinctUntilChanged()
  var artists =
    database
      .artistsBookmarked(
        ArtistSortType.CREATE_DATE,
        true,
      )
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
  var albums =
    context.dataStore.data
      .map {
        (try {
          it[HideExplicitKey]
        } catch (e: Exception) {
          null
        }) ?: false
      }
      .distinctUntilChanged()
      .flatMapLatest { hideExplicit ->
        database.albumsLiked(AlbumSortType.CREATE_DATE, true).map {
          it.filterExplicitAlbums(hideExplicit)
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
  var playlists =
    context.dataStore.data
      .map {
        (try {
          it[HideYoutubeShortsKey]
        } catch (e: Exception) {
          null
        }) ?: false
      }
      .distinctUntilChanged()
      .flatMapLatest { hideYoutubeShorts ->
        database.playlists(PlaylistSortType.CREATE_DATE, true).map {
          it.filterYoutubeShorts(hideYoutubeShorts)
        }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

  val hasPlaylists =
    playlists.map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.Lazily, false)
  val hasSongs =
    database.songsByCreateDateAsc()
      .map { it.isNotEmpty() }
      .stateIn(viewModelScope, SharingStarted.Lazily, false)
  val hasAlbums =
    albums.map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.Lazily, false)
  val hasArtists =
    artists.map { it.isNotEmpty() }.stateIn(viewModelScope, SharingStarted.Lazily, false)
  val hasPodcasts =
    combine(playlists, podcastShows.ids, PodcastProgress.entries) { pls, showIds, progress ->
        pls.any { it.playlist.browseId in showIds && it.playlist.bookmarkedAt != null } ||
          progress.values.any { !it.finished }
      }
      .stateIn(viewModelScope, SharingStarted.Lazily, false)
  val hasLocalSongs =
    database.localSongs()
      .map { it.isNotEmpty() }
      .stateIn(viewModelScope, SharingStarted.Lazily, false)

  init {
    viewModelScope.launch(Dispatchers.IO) {
      albums.collect { albums ->
        albums
          .filter {
            !it.album.isLocal && !it.id.startsWith("LOCAL_ALBUM_") && it.album.songCount == 0
          }
          .forEach { album ->
            YouTube.album(album.id)
              .onSuccess { albumPage ->
                database.query { update(album.album, albumPage, album.artists) }
              }
              .onFailure {
                reportException(it)
                if (it.message?.contains("NOT_FOUND") == true) {
                  database.query { delete(album.album) }
                }
              }
          }
      }
    }
    viewModelScope.launch(Dispatchers.IO) {
      artists.collect { artists ->
        artists
          .map { it.artist }
          .filter {
            !it.isLocal &&
              !it.id.startsWith("LOCAL_ARTIST_") &&
              (it.thumbnailUrl == null ||
                Duration.between(
                  it.lastUpdateTime,
                  LocalDateTime.now(),
                ) > Duration.ofDays(10))
          }
          .forEach { artist ->
            YouTube.artist(artist.id).onSuccess { artistPage ->
              database.query { update(artist, artistPage) }
            }
          }
      }
    }
  }
}

@HiltViewModel
class LibraryViewModel @Inject constructor() : ViewModel() {
  private val curScreen = mutableStateOf(LibraryFilter.LIBRARY)
  val filter: MutableState<LibraryFilter> = curScreen
}
