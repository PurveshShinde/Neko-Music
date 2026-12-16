package com.music.neko.spotify

import com.music.innertube.YouTube
import com.music.innertube.models.Artist
import com.music.innertube.models.SongItem
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.SpotifyTrackMatchEntity
import neko.music.app.spotify.SpotifyMapper
import neko.music.app.spotify.models.SpotifyTrack

@Singleton
open class SpotifyPlaybackResolver {
    private val database: MusicDatabase?

    @Inject
    constructor(database: MusicDatabase) {
        this.database = database
    }

    constructor() {
        this.database = null
    }

    private val trackCache = object : LinkedHashMap<String, SongItem>(1000, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SongItem>?): Boolean = size > 1000
    }
    private val resolutionSemaphore = Semaphore(6)

    open suspend fun resolveTrack(
        track: SpotifyTrack,
        hideExplicit: Boolean = false
    ): SongItem? = try {
        val fastCached = getCached(track.id)
        if (fastCached != null && (!hideExplicit || !fastCached.explicit)) {
            return fastCached
        }

        resolutionSemaphore.withPermit {
            val cachedSong = synchronized(trackCache) { trackCache[track.id] }
            if (cachedSong != null && (!hideExplicit || !cachedSong.explicit)) {
                return@withPermit cachedSong
            }

            if (track.id.isNotBlank()) {
                val dbMatch = database?.getSpotifyTrackMatch(track.id)
                if (dbMatch != null && (!hideExplicit || !track.explicit)) {
                    val reconstructed = SongItem(
                        id = dbMatch.videoId,
                        title = dbMatch.matchedTitle,
                        artists = dbMatch.matchedArtist
                            .split(", ")
                            .filter { it.isNotBlank() }
                            .map { Artist(name = it, id = null) },
                        duration = (track.durationMs / 1000).takeIf { it > 0 },
                        explicit = track.explicit,
                        thumbnail = SpotifyMapper.getTrackThumbnail(track).orEmpty(),
                    )
                    synchronized(trackCache) { trackCache[track.id] = reconstructed }
                    return@withPermit reconstructed
                }
            }

            val isrcBest = SpotifyMapper.buildIsrcQuery(track)?.let { isrcQuery ->
                val isrcResult = YouTube.search(isrcQuery, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                val isrcCandidates = isrcResult?.items?.filterIsInstance<SongItem>().orEmpty()
                findBestMatch(isrcCandidates, track, hideExplicit)
            }

            val bestSong = isrcBest ?: run {
                val query = SpotifyMapper.buildSearchQuery(track)
                val searchResult = YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                val candidateSongs = searchResult?.items?.filterIsInstance<SongItem>().orEmpty()
                findBestMatch(candidateSongs, track, hideExplicit)
            }

            if (bestSong != null) {
                synchronized(trackCache) { trackCache[track.id] = bestSong }
                if (track.id.isNotBlank()) {
                    database?.upsertSpotifyTrackMatch(
                        SpotifyTrackMatchEntity(
                            spotifyTrackId = track.id,
                            videoId = bestSong.id,
                            matchedTitle = bestSong.title,
                            matchedArtist = bestSong.artists.joinToString(", ") { it.name },
                            isUserVerified = false,
                        )
                    )
                }
            }
            bestSong
        }
    } catch (e: Exception) {
        null
    }

    open fun getCached(trackId: String): SongItem? = synchronized(trackCache) { trackCache[trackId] }

    open suspend fun resolveTracks(
        tracks: List<SpotifyTrack>,
        hideExplicit: Boolean = false
    ): Map<String, SongItem> = coroutineScope {
        val uniqueTracks = tracks.distinctBy { it.id }
        val resultMap = ConcurrentHashMap<String, SongItem>()

        uniqueTracks.map { track ->
            async {
                val resolved = resolveTrack(track, hideExplicit)
                if (resolved != null) {
                    resultMap[track.id] = resolved
                }
            }
        }.awaitAll()

        resultMap
    }

    open suspend fun resolveAndFilter(
        tracks: List<SpotifyTrack>,
        hideExplicit: Boolean
    ): List<SongItem> {
        val map = resolveTracks(tracks, hideExplicit)
        return tracks
            .filter { !hideExplicit || !it.explicit }
            .mapNotNull { map[it.id] }
    }

    open fun findBestMatch(
        candidates: List<SongItem>,
        track: SpotifyTrack,
        hideExplicit: Boolean = false
    ): SongItem? = SpotifyMapper.selectBestMatch(candidates, track, hideExplicit)
}
