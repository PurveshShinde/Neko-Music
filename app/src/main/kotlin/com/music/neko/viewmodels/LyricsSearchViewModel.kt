package neko.music.app.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.music.innertube.YouTube
import com.music.innertube.YouTube.SearchFilter.Companion.FILTER_SONG
import com.music.innertube.models.SongItem
import com.music.innertube.models.filterExplicit
import com.music.innertube.models.filterVideoSongs
import com.music.innertube.models.filterYoutubeShorts
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import neko.music.app.constants.HideExplicitKey
import neko.music.app.constants.HideVideoSongsKey
import neko.music.app.constants.HideYoutubeShortsKey
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.LyricsEntity
import neko.music.app.db.entities.Song
import neko.music.app.lyrics.LyricsHelper
import neko.music.app.models.toMediaMetadata
import neko.music.app.utils.dataStore
import neko.music.app.utils.get
import neko.music.app.utils.reportException

data class LocalLyricSearchItem(
  val song: Song,
  val match: LyricSnippetMatch,
  val provider: String,
)

data class OnlineLyricSearchItem(
  val songItem: SongItem,
  val match: LyricSnippetMatch? = null,
  val provider: String? = null,
  val originalIndex: Int = 0,
)

data class LyricsSearchUiState(
  val query: String = "",
  val localMatches: List<LocalLyricSearchItem> = emptyList(),
  val onlineMatches: List<OnlineLyricSearchItem> = emptyList(),
  val isSearchingOnline: Boolean = false,
  val isVerifyingSnippets: Boolean = false,
  val hasCompletedSearch: Boolean = false,
) {
  val hasAnyResults: Boolean
    get() = localMatches.isNotEmpty() || onlineMatches.isNotEmpty()
}

@HiltViewModel
class LyricsSearchViewModel
@Inject
constructor(
  @ApplicationContext private val context: Context,
  private val database: MusicDatabase,
  private val lyricsHelper: LyricsHelper,
) : ViewModel() {

  private val _uiState = MutableStateFlow(LyricsSearchUiState())
  val uiState: StateFlow<LyricsSearchUiState> = _uiState.asStateFlow()

  private var searchJob: Job? = null
  private var lastSubmittedKey: String = ""

  fun submitQuery(rawQuery: String, immediate: Boolean = false) {
    val trimmed = rawQuery.trim()
    val requestKey = "$trimmed|$immediate"
    if (trimmed.isEmpty()) {
      searchJob?.cancel()
      lastSubmittedKey = ""
      _uiState.value = LyricsSearchUiState()
      return
    }
    if (!immediate && requestKey == lastSubmittedKey) return
    lastSubmittedKey = requestKey

    searchJob?.cancel()
    searchJob =
      viewModelScope.launch {
        if (!immediate) {
          delay(DEBOUNCE_MS)
        }

        if (trimmed.length < MIN_QUERY_LENGTH && !immediate) {
          _uiState.value =
            LyricsSearchUiState(
              query = trimmed,
              localMatches = emptyList(),
              onlineMatches = emptyList(),
              isSearchingOnline = false,
              isVerifyingSnippets = false,
              hasCompletedSearch = false,
            )
          return@launch
        }

        _uiState.update {
          it.copy(
            query = trimmed,
            isSearchingOnline = true,
            isVerifyingSnippets = false,
            hasCompletedSearch = false,
          )
        }

        // Phase 1: Instant offline search across saved/cached lyrics in Room.
        val localMatches = withContext(Dispatchers.IO) { searchOfflineLyrics(trimmed) }
        _uiState.update {
          it.copy(
            query = trimmed,
            localMatches = localMatches,
          )
        }

        // Phase 2: Online lyric-phrase lookup via YouTube Music FILTER_SONG.
        val candidates =
          withContext(Dispatchers.IO) { searchOnlineCandidates(trimmed) }

        val localIds = localMatches.map { it.song.id }.toSet()
        val initialOnline =
          candidates
            .filterNot { it.id in localIds }
            .mapIndexed { idx, item ->
              OnlineLyricSearchItem(songItem = item, match = null, provider = null, originalIndex = idx)
            }

        _uiState.update {
          it.copy(
            query = trimmed,
            localMatches = localMatches,
            onlineMatches = initialOnline,
            isSearchingOnline = false,
            isVerifyingSnippets = initialOnline.isNotEmpty(),
            hasCompletedSearch = initialOnline.isEmpty(),
          )
        }

        if (initialOnline.isEmpty()) return@launch

        // Phase 3: Enrich top candidates with exact matched lyric lines (cached DB first, then LyricsHelper).
        val verified = withContext(Dispatchers.IO) { verifyOnlineSnippets(initialOnline, trimmed) }
        val sortedOnline =
          verified.sortedWith(
            compareByDescending<OnlineLyricSearchItem> { it.match != null }
              .thenByDescending { it.match?.score ?: 0 }
              .thenBy { it.originalIndex }
          )

        _uiState.update {
          it.copy(
            query = trimmed,
            onlineMatches = sortedOnline,
            isSearchingOnline = false,
            isVerifyingSnippets = false,
            hasCompletedSearch = true,
          )
        }
      }
  }

  private suspend fun searchOfflineLyrics(query: String): List<LocalLyricSearchItem> {
    val cachedLyrics =
      runCatching { database.searchCachedLyrics(query = query, limit = 24) }
        .getOrDefault(emptyList())
    if (cachedLyrics.isEmpty()) return emptyList()

    val songsById =
      runCatching { database.songsByIds(cachedLyrics.map { it.id }) }
        .getOrDefault(emptyList())
        .associateBy { it.id }

    return cachedLyrics
      .mapNotNull { entity ->
        val song = songsById[entity.id] ?: return@mapNotNull null
        val snippetMatch = LyricsSearchMatcher.extractBestSnippet(entity.lyrics, query) ?: return@mapNotNull null
        LocalLyricSearchItem(song = song, match = snippetMatch, provider = entity.provider)
      }
      .sortedWith(
        compareByDescending<LocalLyricSearchItem> { it.match.score }
          .thenByDescending { it.song.song.inLibrary != null }
          .thenByDescending { it.song.song.totalPlayTime }
      )
  }

  private suspend fun searchOnlineCandidates(query: String): List<SongItem> {
    val hideExplicit = context.dataStore.get(HideExplicitKey, false)
    val hideVideoSongs = context.dataStore.get(HideVideoSongsKey, false)
    val hideYoutubeShorts = context.dataStore.get(HideYoutubeShortsKey, false)

    val combined = LinkedHashMap<String, SongItem>()

    YouTube.search(query, FILTER_SONG)
      .onSuccess { res ->
        res.items
          .filterIsInstance<SongItem>()
          .filterExplicit(hideExplicit)
          .filterVideoSongs(hideVideoSongs)
          .filterYoutubeShorts(hideYoutubeShorts)
          .forEach { combined.putIfAbsent(it.id, it) }
      }
      .onFailure { reportException(it) }

    if (combined.size < 6) {
      YouTube.search("$query lyrics", FILTER_SONG)
        .onSuccess { res ->
          res.items
            .filterIsInstance<SongItem>()
            .filterExplicit(hideExplicit)
            .filterVideoSongs(hideVideoSongs)
            .filterYoutubeShorts(hideYoutubeShorts)
            .forEach { combined.putIfAbsent(it.id, it) }
        }
        .onFailure { reportException(it) }
    }

    return combined.values.take(MAX_ONLINE_RESULTS)
  }

  private suspend fun verifyOnlineSnippets(
    items: List<OnlineLyricSearchItem>,
    query: String,
  ): List<OnlineLyricSearchItem> = coroutineScope {
    val headCount = items.size.coerceAtMost(MAX_VERIFY_CANDIDATES)
    val semaphore = Semaphore(3)

    val headJobs =
      (0 until headCount).map { idx ->
        val entry = items[idx]
        async {
          semaphore.withPermit {
            val cached = runCatching { database.lyrics(entry.songItem.id).firstOrNull() }.getOrNull()
            val rawLyrics: String?
            val providerName: String?
            if (cached != null && cached.lyrics != LyricsEntity.LYRICS_NOT_FOUND && cached.lyrics.isNotBlank()) {
              rawLyrics = cached.lyrics
              providerName = cached.provider
            } else {
              val fetched =
                withTimeoutOrNull(VERIFY_TIMEOUT_MS) {
                  runCatching { lyricsHelper.getLyrics(entry.songItem.toMediaMetadata()) }.getOrNull()
                }
              rawLyrics =
                fetched?.lyrics?.takeIf { it != LyricsEntity.LYRICS_NOT_FOUND && it.isNotBlank() }
              providerName = fetched?.providerName
            }

            val snippet =
              if (!rawLyrics.isNullOrBlank()) {
                LyricsSearchMatcher.extractBestSnippet(rawLyrics, query)
              } else {
                null
              }
            entry.copy(match = snippet, provider = if (snippet != null) providerName else null)
          }
        }
      }

    val verifiedHead = headJobs.awaitAll()
    if (headCount >= items.size) {
      verifiedHead
    } else {
      verifiedHead + items.drop(headCount)
    }
  }

  companion object {
    private const val DEBOUNCE_MS = 380L
    private const val MIN_QUERY_LENGTH = 2
    private const val MAX_ONLINE_RESULTS = 18
    private const val MAX_VERIFY_CANDIDATES = 8
    private const val VERIFY_TIMEOUT_MS = 4_200L
  }
}
