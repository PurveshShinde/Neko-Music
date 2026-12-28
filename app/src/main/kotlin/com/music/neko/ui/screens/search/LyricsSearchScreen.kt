package neko.music.app.ui.screens.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import kotlinx.coroutines.flow.drop
import neko.music.app.LocalPlayerAwareWindowInsets
import neko.music.app.LocalPlayerConnection
import neko.music.app.R
import neko.music.app.extensions.toMediaItem
import neko.music.app.models.toMediaMetadata
import neko.music.app.playback.queues.ListQueue
import neko.music.app.playback.queues.YouTubeQueue
import neko.music.app.ui.component.EmptyPlaceholder
import neko.music.app.ui.component.LocalMenuState
import neko.music.app.ui.component.SongListItem
import neko.music.app.ui.component.YouTubeListItem
import neko.music.app.ui.component.shimmer.ListItemPlaceHolder
import neko.music.app.ui.component.shimmer.ShimmerHost
import neko.music.app.ui.menu.SongMenu
import neko.music.app.ui.menu.YouTubeSongMenu
import neko.music.app.utils.listItemShape
import neko.music.app.viewmodels.LyricSnippetMatch
import neko.music.app.viewmodels.LyricsSearchViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LyricsSearchScreen(
  query: String,
  submitSignal: Int,
  navController: NavController,
  onDismiss: () -> Unit,
  pureBlack: Boolean,
  onSaveHistory: (String) -> Unit = {},
  viewModel: LyricsSearchViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val menuState = LocalMenuState.current
  val playerConnection = LocalPlayerConnection.current ?: return
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()

  val isPlaying by playerConnection.isEffectivelyPlaying.collectAsState()
  val mediaMetadata by playerConnection.mediaMetadata.collectAsState()
  val uiState by viewModel.uiState.collectAsState()

  val lazyListState = rememberLazyListState()

  LaunchedEffect(Unit) {
    snapshotFlow { lazyListState.firstVisibleItemScrollOffset }
      .drop(1)
      .collect { keyboardController?.hide() }
  }

  LaunchedEffect(query) {
    viewModel.submitQuery(query, immediate = false)
  }

  LaunchedEffect(submitSignal) {
    if (submitSignal > 0 && query.isNotBlank()) {
      viewModel.submitQuery(query, immediate = true)
    }
  }

  val bgColor = if (pureBlack) Color.Black else MaterialTheme.colorScheme.background

  LazyColumn(
    state = lazyListState,
    contentPadding =
      LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom).asPaddingValues(),
    modifier = Modifier.fillMaxSize().background(bgColor),
  ) {
    item(key = "lyrics_beta_banner") {
      LyricsSearchBetaBanner(isVerifying = uiState.isVerifyingSnippets)
    }

    if (query.trim().length < 2 && !uiState.hasAnyResults && !uiState.isSearchingOnline) {
      item(key = "lyrics_idle_prompt") {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(
            painter = painterResource(R.drawable.lyrics),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
            modifier = Modifier.size(40.dp),
          )
          Spacer(modifier = Modifier.height(12.dp))
          Text(
            text = stringResource(R.string.lyrics_search_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = stringResource(R.string.lyrics_search_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (uiState.localMatches.isNotEmpty()) {
      item(key = "local_lyrics_header") {
        Text(
          text = stringResource(R.string.lyrics_search_local_section),
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }

      itemsIndexed(
        items = uiState.localMatches,
        key = { _, item -> "local_lyric_${item.song.id}" },
      ) { index, item ->
        Column(modifier = Modifier.fillMaxWidth().animateItem()) {
          SongListItem(
            song = item.song,
            showInLibraryIcon = true,
            isActive = item.song.id == mediaMetadata?.id,
            isPlaying = isPlaying,
            shape = listItemShape(index, uiState.localMatches.size),
            trailingContent = {
              IconButton(
                onClick = {
                  menuState.show {
                    SongMenu(
                      originalSong = item.song,
                      navController = navController,
                      onDismiss = {
                        onDismiss()
                        menuState.dismiss()
                      },
                    )
                  }
                }
              ) {
                Icon(painter = painterResource(R.drawable.more_vert), contentDescription = null)
              }
            },
            modifier =
              Modifier.combinedClickable(
                onClick = {
                  onSaveHistory(query)
                  if (item.song.id == mediaMetadata?.id) {
                    playerConnection.togglePlayPause()
                  } else {
                    val queueSongs = uiState.localMatches.map { it.song.toMediaItem() }
                    playerConnection.playQueue(
                      ListQueue(
                        title = context.getString(R.string.queue_searched_songs),
                        items = queueSongs,
                        startIndex = index,
                      )
                    )
                  }
                },
                onLongClick = {
                  haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                  menuState.show {
                    SongMenu(
                      originalSong = item.song,
                      navController = navController,
                      onDismiss = {
                        onDismiss()
                        menuState.dismiss()
                      },
                    )
                  }
                },
              ),
          )
          LyricMatchQuoteChip(match = item.match, subtitleNote = item.provider)
        }
      }
    }

    if (uiState.isSearchingOnline) {
      item(key = "lyrics_shimmer") {
        ShimmerHost {
          Column(modifier = Modifier.padding(top = 6.dp)) {
            repeat(5) { ListItemPlaceHolder() }
          }
        }
      }
    } else if (uiState.onlineMatches.isNotEmpty()) {
      item(key = "online_lyrics_header") {
        Text(
          text = stringResource(R.string.lyrics_search_online_section),
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
      }

      itemsIndexed(
        items = uiState.onlineMatches,
        key = { _, item -> "online_lyric_${item.songItem.id}" },
      ) { index, item ->
        val ytItem = item.songItem
        Column(modifier = Modifier.fillMaxWidth().animateItem()) {
          YouTubeListItem(
            item = ytItem,
            isActive = mediaMetadata?.id == ytItem.id,
            isPlaying = isPlaying,
            shape = listItemShape(index, uiState.onlineMatches.size),
            trailingContent = {
              IconButton(
                onClick = {
                  menuState.show {
                    YouTubeSongMenu(
                      song = ytItem,
                      navController = navController,
                      onDismiss = {
                        menuState.dismiss()
                        onDismiss()
                      },
                    )
                  }
                }
              ) {
                Icon(painter = painterResource(R.drawable.more_vert), contentDescription = null)
              }
            },
            modifier =
              Modifier.combinedClickable(
                onClick = {
                  onSaveHistory(query)
                  if (ytItem.id == mediaMetadata?.id) {
                    playerConnection.togglePlayPause()
                  } else {
                    playerConnection.playQueue(YouTubeQueue.radio(ytItem.toMediaMetadata()))
                    onDismiss()
                  }
                },
                onLongClick = {
                  haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                  menuState.show {
                    YouTubeSongMenu(
                      song = ytItem,
                      navController = navController,
                      onDismiss = {
                        menuState.dismiss()
                        onDismiss()
                      },
                    )
                  }
                },
              ),
          )
          val match = item.match
          if (match != null) {
            LyricMatchQuoteChip(match = match, subtitleNote = item.provider)
          } else {
            Text(
              text = stringResource(R.string.lyrics_search_matched_via_yt),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
              modifier = Modifier.padding(start = 76.dp, end = 20.dp, bottom = 8.dp),
            )
          }
        }
      }
    } else if (uiState.hasCompletedSearch && !uiState.hasAnyResults) {
      item(key = "lyrics_empty_result") {
        EmptyPlaceholder(
          icon = R.drawable.lyrics,
          text = stringResource(R.string.lyrics_search_no_results),
        )
      }
    }
  }
}

@Composable
private fun LyricsSearchBetaBanner(isVerifying: Boolean) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        painter = painterResource(R.drawable.lyrics),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = stringResource(R.string.search_by_lyrics),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f),
      )
      if (isVerifying) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CircularProgressIndicator(
            strokeWidth = 2.dp,
            modifier = Modifier.size(12.dp),
          )
          Text(
            text = stringResource(R.string.lyrics_search_verifying),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = stringResource(R.string.lyrics_search_beta_badge),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun LyricMatchQuoteChip(
  match: LyricSnippetMatch,
  subtitleNote: String?,
) {
  val highlightColor = MaterialTheme.colorScheme.primary
  val annotated =
    remember(match.snippet, match.highlightTokens, highlightColor) {
      buildHighlightedSnippet(
        snippet = match.snippet,
        highlightTokens = match.highlightTokens,
        highlightColor = highlightColor,
      )
    }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier =
      Modifier.fillMaxWidth()
        .padding(start = 72.dp, end = 16.dp, bottom = 8.dp)
        .clip(RoundedCornerShape(12.dp)),
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
      Text(
        text = annotated,
        style =
          MaterialTheme.typography.bodySmall.copy(
            fontStyle = FontStyle.Italic,
            lineHeight = 16.sp,
          ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      if (!subtitleNote.isNullOrBlank()) {
        Text(
          text = subtitleNote,
          style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
          modifier = Modifier.padding(top = 2.dp),
        )
      }
    }
  }
}

private fun buildHighlightedSnippet(
  snippet: String,
  highlightTokens: List<String>,
  highlightColor: Color,
): AnnotatedString = buildAnnotatedString {
  append("“")
  append(snippet)
  append("”")
  val lower = snippet.lowercase()
  for (token in highlightTokens) {
    if (token.length < 2) continue
    val needle = token.lowercase()
    var startIndex = 0
    while (startIndex < lower.length) {
      val found = lower.indexOf(needle, startIndex = startIndex)
      if (found < 0) break
      addStyle(
        style = SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold),
        start = found + 1,
        end = found + 1 + needle.length,
      )
      startIndex = found + needle.length
    }
  }
}
