package neko.music.app.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.music.innertube.models.SongItem
import com.music.innertube.models.YTItem
import com.music.innertube.pages.HomePage
import neko.music.app.LocalPlayerConnection
import neko.music.app.R
import neko.music.app.constants.ThumbnailCornerRadius
import neko.music.app.db.entities.Playlist
import neko.music.app.extensions.toMediaItem
import neko.music.app.models.toMediaMetadata
import neko.music.app.playback.queues.ListQueue
import neko.music.app.utils.EpisodeProgress
import neko.music.app.utils.PodcastPersonalizationStore
import neko.music.app.utils.listItemShape

/**
 * The top of the Podcast chip: followed shows, episodes in progress and the latest episodes of the
 * followed shows. YouTube's own podcast shelves follow below.
 */
fun LazyListScope.podcastHome(
  followed: List<Playlist>,
  inProgress: List<EpisodeProgress>,
  newEpisodes: List<SongItem>,
  navController: NavController,
  madeForYou: List<YTItem> = emptyList(),
  becauseYouListenTo: List<HomePage.Section> = emptyList(),
  topCategories: List<String> = emptyList(),
  pinnedCategories: Set<String> = emptySet(),
  sectionOrder: List<String> = PodcastPersonalizationStore.DEFAULT_SECTION_ORDER,
  hiddenSections: Set<String> = emptySet(),
  onPinCategory: (String) -> Unit = {},
  onOpenCustomize: (() -> Unit)? = null,
  listeningSummaryText: String? = null,
  ytGridItem: (@Composable (YTItem) -> Unit)? = null,
) {
  val hasMadeForYouSection =
    PodcastPersonalizationStore.SECTION_MADE_FOR_YOU !in hiddenSections &&
      madeForYou.isNotEmpty() &&
      ytGridItem != null

  if (!listeningSummaryText.isNullOrBlank() || (onOpenCustomize != null && !hasMadeForYouSection)) {
    item(key = "podcast_home_customize_header") {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (!listeningSummaryText.isNullOrBlank()) {
          Text(
            text = listeningSummaryText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Spacer(Modifier)
        }
        if (onOpenCustomize != null && !hasMadeForYouSection) {
          IconButton(onClick = onOpenCustomize) {
            Icon(
              painter = painterResource(R.drawable.tune),
              contentDescription = "Customize podcast feed",
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }
    }
  }

  sectionOrder
    .filterNot { it in hiddenSections }
    .forEach { sectionKey ->
      when (sectionKey) {
        PodcastPersonalizationStore.SECTION_CONTINUE_LISTENING -> {
          continueListening(inProgress, keyPrefix = "podcast_home")
        }

        PodcastPersonalizationStore.SECTION_MADE_FOR_YOU -> {
          if (madeForYou.isNotEmpty() && ytGridItem != null) {
            item(key = "podcast_home_made_for_you_title") {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                NavigationTitle(
                  title = "Made for You",
                  modifier = Modifier.weight(1f),
                )
                if (onOpenCustomize != null) {
                  IconButton(
                    onClick = onOpenCustomize,
                    modifier = Modifier.padding(end = 8.dp),
                  ) {
                    Icon(
                      painter = painterResource(R.drawable.tune),
                      contentDescription = "Customize podcast feed",
                      modifier = Modifier.size(20.dp),
                    )
                  }
                }
              }
            }
            item(key = "podcast_home_made_for_you") {
              LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                items(madeForYou, key = { "mfy_${it.id}" }) { item ->
                  ytGridItem(item)
                }
              }
            }
          }
        }

        PodcastPersonalizationStore.SECTION_BECAUSE_YOU_LISTEN -> {
          if (becauseYouListenTo.isNotEmpty() && ytGridItem != null) {
            becauseYouListenTo.forEachIndexed { idx, section ->
              item(key = "podcast_home_byl_title_$idx") {
                NavigationTitle(title = section.title)
              }
              item(key = "podcast_home_byl_$idx") {
                LazyRow(
                  contentPadding = PaddingValues(horizontal = 16.dp),
                  horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                  items(section.items, key = { "byl_${idx}_${it.id}" }) { item ->
                    ytGridItem(item)
                  }
                }
              }
            }
          }
        }

        PodcastPersonalizationStore.SECTION_TOP_CATEGORIES -> {
          if (topCategories.isNotEmpty()) {
            item(key = "podcast_home_top_categories_title") {
              NavigationTitle(title = "Your Top Categories")
            }
            item(key = "podcast_home_top_categories") {
              LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                items(topCategories, key = { "cat_$it" }) { category ->
                  val isPinned = category in pinnedCategories
                  FilterChip(
                    selected = isPinned,
                    onClick = { onPinCategory(category) },
                    label = { Text(category) },
                  )
                }
              }
            }
          }
        }

        PodcastPersonalizationStore.SECTION_NEW_EPISODES -> {
          if (newEpisodes.isNotEmpty()) {
            item(key = "podcast_home_new_title") {
              NavigationTitle(title = stringResource(R.string.new_episodes))
            }
            itemsIndexed(newEpisodes, key = { _, it -> "podcast_home_new_${it.id}" }) {
              index,
              episode ->
              val playerConnection = LocalPlayerConnection.current
              val queueTitle = stringResource(R.string.new_episodes)
              YouTubeListItem(
                item = episode,
                isSwipeable = false,
                thumbnailSize = 58.dp,
                shape = listItemShape(index = index, count = newEpisodes.size),
                modifier =
                  Modifier.clickable {
                    // Continue with the next new episodes once this one ends.
                    playerConnection?.playQueue(
                      ListQueue(
                        title = queueTitle,
                        items = newEpisodes.map { it.toMediaMetadata().toMediaItem() },
                        startIndex = index,
                      )
                    )
                  },
              )
            }
          }
        }

        PodcastPersonalizationStore.SECTION_YOUR_PODCASTS -> {
          if (followed.isNotEmpty()) {
            item(key = "podcast_home_followed_title") {
              NavigationTitle(title = stringResource(R.string.your_podcasts))
            }
            item(key = "podcast_home_followed") {
              LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                items(followed, key = { it.id }) { show ->
                  val browseId = show.playlist.browseId ?: return@items
                  Column(
                    Modifier.width(140.dp).clickable {
                      navController.navigate("online_playlist/$browseId")
                    }
                  ) {
                    AsyncImage(
                      model = show.playlist.thumbnailUrl ?: show.thumbnails.firstOrNull(),
                      contentDescription = null,
                      contentScale = ContentScale.Crop,
                      modifier =
                        Modifier.fillMaxWidth()
                          .aspectRatio(1f)
                          .clip(RoundedCornerShape(ThumbnailCornerRadius)),
                    )
                    Text(
                      text = show.playlist.name,
                      style = MaterialTheme.typography.bodyMedium,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.padding(top = 6.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
}
