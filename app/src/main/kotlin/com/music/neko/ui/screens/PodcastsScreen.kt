package neko.music.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.models.YTItem
import kotlin.math.min
import kotlinx.coroutines.launch
import neko.music.app.LocalPlayerAwareWindowInsets
import neko.music.app.LocalPlayerConnection
import neko.music.app.R
import neko.music.app.constants.ListItemHeight
import neko.music.app.constants.ListThumbnailSize
import neko.music.app.constants.ThumbnailCornerRadius
import neko.music.app.extensions.toMediaItem
import neko.music.app.models.toMediaMetadata
import neko.music.app.playback.queues.ListQueue
import neko.music.app.playback.queues.YouTubeQueue
import neko.music.app.ui.component.EmptyPlaceholder
import neko.music.app.ui.component.LocalMenuState
import neko.music.app.ui.component.NavigationTitle
import neko.music.app.ui.component.YouTubeGridItem
import neko.music.app.ui.component.YouTubeListItem
import neko.music.app.ui.component.podcastHome
import neko.music.app.ui.component.rememberEpisodesInProgress
import neko.music.app.ui.component.shimmer.GridItemPlaceHolder
import neko.music.app.ui.component.shimmer.ShimmerHost
import neko.music.app.ui.component.shimmer.TextPlaceholder
import neko.music.app.ui.menu.YouTubeAlbumMenu
import neko.music.app.ui.menu.YouTubeArtistMenu
import neko.music.app.ui.menu.YouTubePlaylistMenu
import neko.music.app.ui.menu.YouTubeSongMenu
import neko.music.app.utils.listItemShape
import neko.music.app.viewmodels.PodcastsViewModel

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PodcastsScreen(
  navController: NavController,
  viewModel: PodcastsViewModel = hiltViewModel(),
) {
  val menuState = LocalMenuState.current
  val playerConnection = LocalPlayerConnection.current ?: return
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()

  val isPlaying by playerConnection.isPlaying.collectAsState()
  val mediaMetadata by playerConnection.mediaMetadata.collectAsState()

  val followedPodcasts by viewModel.podcasts.collectAsState()
  val newEpisodes by viewModel.newEpisodes.collectAsState()
  val episodesInProgress = rememberEpisodesInProgress(limit = 10)
  val podcastPage by viewModel.podcastPage.collectAsState()
  val madeForYou by viewModel.madeForYouItems.collectAsState()
  val becauseYouListenTo by viewModel.becauseYouListenToSections.collectAsState()
  val topCategories by viewModel.topCategories.collectAsState()
  val listeningPatterns by viewModel.listeningPatterns.collectAsState()
  val pinnedCategories by
    neko.music.app.utils.PodcastPersonalizationStore.pinnedCategories.collectAsState()
  val sectionOrder by
    neko.music.app.utils.PodcastPersonalizationStore.sectionOrder.collectAsState()
  val hiddenSections by
    neko.music.app.utils.PodcastPersonalizationStore.hiddenSections.collectAsState()
  val likedCreatorIds by
    neko.music.app.utils.PodcastPersonalizationStore.likedCreatorIds.collectAsState()
  val notInterestedIds by
    neko.music.app.utils.PodcastPersonalizationStore.notInterestedIds.collectAsState()
  val blockedCreatorIds by
    neko.music.app.utils.PodcastPersonalizationStore.blockedCreatorIds.collectAsState()
  var showCustomizeDialog by remember { mutableStateOf(false) }
  var feedbackTargetItem by remember { mutableStateOf<YTItem?>(null) }
  val context = androidx.compose.ui.platform.LocalContext.current
  val isLoading by viewModel.isLoading.collectAsState()
  val isLoadingMore by viewModel.isLoadingMore.collectAsState()

  val lazylistState = rememberLazyListState()

  val backStackEntry = navController.currentBackStackEntry
  val scrollToTop by
    backStackEntry?.savedStateHandle?.getStateFlow("scrollToTop", false)?.collectAsState()
      ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

  LaunchedEffect(scrollToTop) {
    if (scrollToTop) {
      lazylistState.animateScrollToItem(0)
      backStackEntry?.savedStateHandle?.set("scrollToTop", false)
    }
  }

  LaunchedEffect(Unit) {
    viewModel.loadNewEpisodes()
    viewModel.loadPodcastRecommendations()
  }

  LaunchedEffect(lazylistState) {
    snapshotFlow {
      lazylistState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to
        lazylistState.layoutInfo.totalItemsCount
    }
      .collect { (lastVisible, total) ->
        if (lastVisible != null && total > 0 && lastVisible >= total - 3) {
          viewModel.loadMoreRecommendations()
        }
      }
  }

  BackHandler(enabled = lazylistState.firstVisibleItemIndex > 0) {
    scope.launch { lazylistState.animateScrollToItem(0) }
  }

  val ytGridItem: @Composable (YTItem) -> Unit = { item ->
    YouTubeGridItem(
      item = item,
      isActive = item.id in listOf(mediaMetadata?.album?.id, mediaMetadata?.id),
      isPlaying = isPlaying,
      coroutineScope = scope,
      thumbnailRatio = 1f,
      forceCrop = true,
      modifier =
        Modifier.combinedClickable(
          onClick = {
            when (item) {
              is SongItem ->
                playerConnection.playQueue(
                  YouTubeQueue(
                    item.endpoint ?: WatchEndpoint(videoId = item.id),
                    item.toMediaMetadata(),
                  )
                )
              is AlbumItem -> navController.navigate("album/${item.id}")
              is ArtistItem -> navController.navigate("artist/${item.id}")
              is PlaylistItem ->
                navController.navigate("online_playlist/${item.id.removePrefix("VL")}")
            }
          },
          onLongClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            feedbackTargetItem = item
          },
        ),
    )
  }

  PullToRefreshBox(
    isRefreshing = isLoading,
    onRefresh = { viewModel.refresh() },
    modifier = Modifier.fillMaxSize(),
  ) {
    LazyColumn(
      state = lazylistState,
      contentPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues(),
      modifier = Modifier.fillMaxSize(),
    ) {
      val listeningMinutes = (listeningPatterns.totalListenedMs / 60_000L).toInt()
      val listeningSummary =
        when {
          listeningMinutes > 0 && listeningPatterns.completedCount > 0 ->
            "${listeningMinutes}m listened • ${listeningPatterns.completedCount} completed"
          listeningMinutes > 0 -> "${listeningMinutes}m listened"
          listeningPatterns.completedCount > 0 -> "${listeningPatterns.completedCount} completed"
          else -> null
        }
      podcastHome(
        followed = followedPodcasts,
        inProgress = episodesInProgress,
        newEpisodes = newEpisodes,
        navController = navController,
        madeForYou = madeForYou,
        becauseYouListenTo = becauseYouListenTo,
        topCategories = topCategories,
        pinnedCategories = pinnedCategories,
        sectionOrder = sectionOrder,
        hiddenSections = hiddenSections,
        onPinCategory = { neko.music.app.utils.PodcastPersonalizationStore.togglePinCategory(it) },
        onOpenCustomize = { showCustomizeDialog = true },
        listeningSummaryText = listeningSummary,
        ytGridItem = ytGridItem,
      )

      val sections = podcastPage?.sections.orEmpty()
      sections.forEachIndexed { sectionIndex, sectionData ->
        val rawItems = sectionData.items
        if (rawItems.isEmpty()) return@forEachIndexed

        val sectionSongs = rawItems.filterIsInstance<SongItem>()
        val hasPlayableSongs = sectionSongs.isNotEmpty()
        val isSongsOnlySection = rawItems.all { it is SongItem }

        item(key = "podcast_section_title_$sectionIndex") {
          NavigationTitle(
            title = sectionData.title,
            label = sectionData.label,
            thumbnail =
              sectionData.thumbnail?.let { thumbnailUrl ->
                {
                  val shape = RoundedCornerShape(ThumbnailCornerRadius)
                  AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.size(ListThumbnailSize).clip(shape),
                  )
                }
              },
            onClick =
              sectionData.endpoint?.let { endpoint ->
                {
                  when {
                    endpoint.browseId == "FEmusic_moods_and_genres" ->
                      navController.navigate("mood_and_genres")
                    endpoint.params != null ->
                      navController.navigate(
                        "youtube_browse/${endpoint.browseId}?params=${endpoint.params}"
                      )
                    else -> navController.navigate("browse/${endpoint.browseId}")
                  }
                }
              },
            onPlayAllClick =
              if (hasPlayableSongs) {
                {
                  playerConnection.playQueue(
                    ListQueue(
                      title = sectionData.title,
                      items = sectionSongs.map { it.toMediaMetadata().toMediaItem() },
                    )
                  )
                }
              } else null,
            modifier = Modifier.animateItem(),
          )
        }

        if (isSongsOnlySection) {
          item(key = "podcast_section_list_$sectionIndex") {
            val rowCount = min(4, sectionSongs.size).coerceAtLeast(1)
            LazyHorizontalGrid(
              state = rememberLazyGridState(),
              rows = GridCells.Fixed(rowCount),
              contentPadding =
                WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues(),
              modifier = Modifier.fillMaxWidth().height(ListItemHeight * rowCount).animateItem(),
            ) {
              itemsIndexed(
                items = sectionSongs.distinctBy { it.id },
                key = { _, it -> it.id },
              ) { index, song ->
                YouTubeListItem(
                  item = song,
                  isActive = song.id == mediaMetadata?.id,
                  isPlaying = isPlaying,
                  isSwipeable = false,
                  shape = listItemShape(index = index % rowCount, count = rowCount),
                  trailingContent = {
                    IconButton(
                      onClick = {
                        menuState.show {
                          YouTubeSongMenu(
                            song = song,
                            navController = navController,
                            onDismiss = menuState::dismiss,
                          )
                        }
                      }
                    ) {
                      Icon(
                        painter = painterResource(R.drawable.more_vert),
                        contentDescription = null,
                      )
                    }
                  },
                  modifier =
                    Modifier.width(320.dp)
                      .combinedClickable(
                        onClick = {
                          playerConnection.playQueue(
                            YouTubeQueue(
                              song.endpoint ?: WatchEndpoint(videoId = song.id),
                              song.toMediaMetadata(),
                            )
                          )
                        },
                        onLongClick = {
                          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                          menuState.show {
                            YouTubeSongMenu(
                              song = song,
                              navController = navController,
                              onDismiss = menuState::dismiss,
                            )
                          }
                        },
                      ),
                )
              }
            }
          }
        } else {
          item(key = "podcast_section_row_$sectionIndex") {
            LazyRow(
              contentPadding =
                WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues(),
              modifier = Modifier.animateItem(),
            ) {
              items(rawItems.distinctBy { it.id }, key = { it.id }) { item -> ytGridItem(item) }
            }
          }
        }
      }

      if (isLoading || isLoadingMore) {
        item(key = "podcast_loading_shimmer") {
          ShimmerHost(modifier = Modifier.animateItem()) {
            TextPlaceholder(
              height = 28.dp,
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).width(160.dp),
            )
            Row(
              modifier =
                Modifier.horizontalScroll(rememberScrollState())
                  .padding(
                    WindowInsets.systemBars.only(WindowInsetsSides.Horizontal).asPaddingValues()
                  ),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              repeat(4) { GridItemPlaceHolder() }
            }
          }
        }
      }

      if (
        !isLoading &&
          followedPodcasts.isEmpty() &&
          episodesInProgress.isEmpty() &&
          newEpisodes.isEmpty() &&
          sections.isEmpty()
      ) {
        item(key = "podcast_empty") {
          Box(modifier = Modifier.fillMaxWidth().padding(top = 64.dp)) {
            EmptyPlaceholder(
              icon = R.drawable.radio,
              text = stringResource(R.string.library_podcast_empty),
            )
          }
        }
      }
    }
  }

  if (showCustomizeDialog) {
    val labels =
      mapOf(
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_CONTINUE_LISTENING to
          "Continue Listening",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_MADE_FOR_YOU to "Made for You",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_BECAUSE_YOU_LISTEN to
          "Because You Listen To",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_TOP_CATEGORIES to
          "Your Top Categories",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_NEW_EPISODES to "New Episodes",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_YOUR_PODCASTS to "Your Podcasts",
        neko.music.app.utils.PodcastPersonalizationStore.SECTION_CATEGORIES to
          "Podcast Categories",
      )
    AlertDialog(
      onDismissRequest = { showCustomizeDialog = false },
      title = { Text("Customize Podcast Feed") },
      text = {
        Column(modifier = Modifier.fillMaxWidth()) {
          sectionOrder.forEachIndexed { index, key ->
            val isVisible = key !in hiddenSections
            Row(
              modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = isVisible,
                onCheckedChange = {
                  neko.music.app.utils.PodcastPersonalizationStore.toggleSectionVisibility(key)
                },
              )
              Text(
                text = labels[key] ?: key,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
              )
              IconButton(
                onClick = { neko.music.app.utils.PodcastPersonalizationStore.moveSection(key, -1) },
                enabled = index > 0,
              ) {
                Icon(
                  painter = painterResource(R.drawable.arrow_upward),
                  contentDescription = "Move up",
                  modifier = Modifier.size(18.dp),
                )
              }
              IconButton(
                onClick = { neko.music.app.utils.PodcastPersonalizationStore.moveSection(key, 1) },
                enabled = index < sectionOrder.lastIndex,
              ) {
                Icon(
                  painter = painterResource(R.drawable.arrow_downward),
                  contentDescription = "Move down",
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showCustomizeDialog = false }) {
          Text(stringResource(android.R.string.ok))
        }
      },
      dismissButton = {
        TextButton(
          onClick = { neko.music.app.utils.PodcastPersonalizationStore.resetToDefaults() }
        ) {
          Text("Reset")
        }
      },
    )
  }

  feedbackTargetItem?.let { item ->
    val creatorKey =
      when (item) {
        is SongItem -> item.artists.firstOrNull()?.let { it.id ?: it.name }
        is AlbumItem -> item.artists?.firstOrNull()?.let { it.id ?: it.name }
        is PlaylistItem -> item.author?.let { it.id ?: it.name } ?: item.id
        is ArtistItem -> item.id
      }
    val isCreatorLiked = creatorKey != null && creatorKey in likedCreatorIds
    val isNotInterested = item.id in notInterestedIds
    val isCreatorBlocked = creatorKey != null && creatorKey in blockedCreatorIds

    AlertDialog(
      onDismissRequest = { feedbackTargetItem = null },
      title = { Text(item.title, maxLines = 2) },
      text = {
        Column(modifier = Modifier.fillMaxWidth()) {
          TextButton(
            onClick = {
              if (creatorKey != null) {
                if (isCreatorLiked) {
                  neko.music.app.utils.PodcastPersonalizationStore.unlikeCreator(creatorKey)
                } else {
                  neko.music.app.utils.PodcastPersonalizationStore.likeCreator(creatorKey)
                }
              }
              neko.music.app.utils.PodcastPersonalizationStore.toggleLike(item.id)
              android.widget.Toast.makeText(
                context,
                if (isCreatorLiked) "Removed More Like This" else "We'll recommend more like this",
                android.widget.Toast.LENGTH_SHORT,
              ).show()
              feedbackTargetItem = null
            }
          ) {
            Text(if (isCreatorLiked) "Undo: More like this" else "More like this")
          }

          TextButton(
            onClick = {
              if (isNotInterested) {
                neko.music.app.utils.PodcastPersonalizationStore.removeNotInterested(item.id)
              } else {
                neko.music.app.utils.PodcastPersonalizationStore.markNotInterested(item.id)
              }
              android.widget.Toast.makeText(
                context,
                if (isNotInterested) "Restored to recommendations" else "Marked as not interested",
                android.widget.Toast.LENGTH_SHORT,
              ).show()
              feedbackTargetItem = null
            }
          ) {
            Text(if (isNotInterested) "Undo: Not interested" else "Not interested")
          }

          if (creatorKey != null) {
            TextButton(
              onClick = {
                if (isCreatorBlocked) {
                  neko.music.app.utils.PodcastPersonalizationStore.unblockCreator(creatorKey)
                } else {
                  neko.music.app.utils.PodcastPersonalizationStore.blockCreator(creatorKey)
                }
                android.widget.Toast.makeText(
                  context,
                  if (isCreatorBlocked) "Creator unblocked" else "Creator hidden from recommendations",
                  android.widget.Toast.LENGTH_SHORT,
                ).show()
                feedbackTargetItem = null
              }
            ) {
              Text(
                if (isCreatorBlocked) "Undo: Don't recommend this creator"
                else "Don't recommend this creator"
              )
            }
          }

          TextButton(
            onClick = {
              feedbackTargetItem = null
              menuState.show {
                when (item) {
                  is SongItem ->
                    YouTubeSongMenu(
                      song = item,
                      navController = navController,
                      onDismiss = menuState::dismiss,
                    )
                  is AlbumItem ->
                    YouTubeAlbumMenu(
                      albumItem = item,
                      navController = navController,
                      onDismiss = menuState::dismiss,
                    )
                  is ArtistItem -> YouTubeArtistMenu(artist = item, onDismiss = menuState::dismiss)
                  is PlaylistItem ->
                    YouTubePlaylistMenu(
                      playlist = item,
                      coroutineScope = scope,
                      onDismiss = menuState::dismiss,
                    )
                }
              }
            }
          ) {
            Text("More options")
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { feedbackTargetItem = null }) {
          Text(stringResource(android.R.string.cancel))
        }
      },
    )
  }
}
