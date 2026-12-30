package neko.music.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.innertube.utils.parseCookieString
import neko.music.app.BuildConfig
import neko.music.app.R
import neko.music.app.constants.AccountEmailKey
import neko.music.app.constants.AudioQuality
import neko.music.app.constants.AudioQualityKey
import neko.music.app.constants.InnerTubeCookieKey
import neko.music.app.constants.UseLoginForBrowse
import neko.music.app.constants.YtmSyncKey
import neko.music.app.ui.component.Material3SettingsGroup
import neko.music.app.ui.component.Material3SettingsItem
import neko.music.app.utils.rememberEnumPreference
import neko.music.app.utils.rememberPreference
import neko.music.app.viewmodels.HomeViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingDialoge(
  onDismissRequest: () -> Unit,
  onNavigate: (String) -> Unit,
  homeViewModel: HomeViewModel
) {
  val uriHandler = LocalUriHandler.current
  val (audioQuality) = rememberEnumPreference(AudioQualityKey, defaultValue = AudioQuality.OPUS)
  val (innerTubeCookie, _) = rememberPreference(InnerTubeCookieKey, "")
  val isLoggedIn =
    remember(innerTubeCookie) {
      innerTubeCookie.isNotEmpty() && "SAPISID" in parseCookieString(innerTubeCookie)
    }

  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    sheetState = sheetState,
    dragHandle = { BottomSheetDefaults.DragHandle() },
    containerColor = MaterialTheme.colorScheme.surfaceContainer
  ) {
    val primaryColor = MaterialTheme.colorScheme.onSurface
    val onSecondaryColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(bottom = 32.dp, start = 16.dp, end = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // Header
      // Removed Echo Music text

      // Integrations & Quick Menu Group
      Material3SettingsGroup(
        title = "Account & Integration",
        compact = true,
        items =
          buildList {
            add(
              Material3SettingsItem(
                title = { Text("Account & Integration") },
                description = { Text("Subsonic, Jellyfin, Spotify, Discord & Last.fm") },
                icon = painterResource(R.drawable.account),
                onClick = {
                  onDismissRequest()
                  onNavigate("settings/account")
                }
              )
            )
            add(
              Material3SettingsItem(
                title = {
                  Text(androidx.compose.ui.res.stringResource(R.string.ai_lyrics_translation))
                },
                description = {
                  Text(androidx.compose.ui.res.stringResource(R.string.setting_desc_ai))
                },
                customIcon = {
                  Text(
                    text = "Ai",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                  )
                },
                onClick = {
                  onDismissRequest()
                  onNavigate("settings/ai")
                }
              )
            )
            add(
              Material3SettingsItem(
                title = { Text("Extensions") },
                description = { Text("Manage third-party content plugins") },
                icon = androidx.compose.ui.res.painterResource(neko.music.app.R.drawable.extension),
                onClick = {
                  onDismissRequest()
                  onNavigate("settings/extensions")
                }
              )
            )
            add(
              Material3SettingsItem(
                title = {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Neko Wrapped")
                    Spacer(Modifier.width(8.dp))
                    Surface(
                      color = MaterialTheme.colorScheme.primaryContainer,
                      shape = RoundedCornerShape(6.dp)
                    ) {
                      Text(
                        text = "2026",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.copy(
                          fontWeight = FontWeight.Bold,
                          fontSize = 10.sp
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                      )
                    }
                  }
                },
                description = { Text("Your year in sound & personal music recap") },
                icon = painterResource(R.drawable.ic_echo_wrapped),
                onClick = {
                  onDismissRequest()
                  onNavigate("wrapped")
                }
              )
            )
          }
      )

      Material3SettingsGroup(
        title = "App",
        compact = true,
        items =
          listOf(
            Material3SettingsItem(
              title = { Text(androidx.compose.ui.res.stringResource(R.string.settings)) },
              description = {
                Text(androidx.compose.ui.res.stringResource(R.string.setting_desc_settings_main))
              },
              icon = painterResource(R.drawable.settings),
              onClick = {
                onDismissRequest()
                onNavigate("settings")
              }
            ),
            Material3SettingsItem(
              title = { Text("About") },
              icon = painterResource(R.drawable.info),
              trailingContent = {
                Text(
                  BuildConfig.VERSION_NAME,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              },
              onClick = {
                onDismissRequest()
                onNavigate("settings/about")
              }
            )
          )
      )

      // Footer Links
      Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
      ) {
        Text(
          text = "Just vibe to the music — the dev's got the rest handled.",
          style = MaterialTheme.typography.bodySmall,
          color = onSecondaryColor,
          modifier = Modifier.padding(4.dp),
          textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
      }
    }
  }
}
