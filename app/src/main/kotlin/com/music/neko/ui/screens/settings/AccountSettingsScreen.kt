package neko.music.app.ui.screens.settings

import neko.music.app.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.music.innertube.YouTube
import com.music.innertube.utils.parseCookieString
import neko.music.app.LocalPlayerAwareWindowInsets
import neko.music.app.constants.*
import neko.music.app.models.AccountData
import neko.music.app.ui.component.*
import neko.music.app.ui.utils.backToMain
import neko.music.app.utils.rememberPreference
import neko.music.app.viewmodels.AccountSettingsViewModel
import neko.music.app.viewmodels.HomeViewModel
import kotlinx.serialization.json.Json

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AccountSettingsScreen(
  navController: NavController,
  scrollBehavior: TopAppBarScrollBehavior,
  highlightKey: String? = null
) {
  val scrollState = androidx.compose.foundation.rememberScrollState()

  val context = LocalContext.current

  val (listenBrainzToken, onListenBrainzTokenChange) = rememberPreference(ListenBrainzTokenKey, "")

  val cloudEntryPoint = remember {
    dagger.hilt.android.EntryPointAccessors.fromApplication(
      context.applicationContext,
      com.music.neko.cloud.CloudEntryPoint::class.java
    )
  }
  val navidromeRepo = remember { cloudEntryPoint.navidromeRepository() }
  val jellyfinRepo = remember { cloudEntryPoint.jellyfinRepository() }

  val navidromeConnected by navidromeRepo.isLoggedInFlow.collectAsState()
  val navidromeServer by navidromeRepo.serverUrlFlow.collectAsState()
  val navidromeUser by navidromeRepo.usernameFlow.collectAsState()

  val jellyfinConnected by jellyfinRepo.isLoggedInFlow.collectAsState()
  val jellyfinServer by jellyfinRepo.serverUrlFlow.collectAsState()
  val jellyfinUser by jellyfinRepo.usernameFlow.collectAsState()

  var showListenBrainzTokenEditor by remember { mutableStateOf(false) }

  Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = {
      TopAppBar(
        title = { Text("Account & Integration") },
        navigationIcon = {
          IconButton(onClick = navController::navigateUp, onLongClick = navController::backToMain) {
            Icon(painterResource(R.drawable.arrow_back), contentDescription = null)
          }
        },
        scrollBehavior = scrollBehavior
      )
    }
  ) { padding ->
    Column(
      modifier =
        Modifier.padding(padding)
          .windowInsetsPadding(
            LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal)
          )
          .verticalScroll(scrollState)
          .padding(horizontal = 16.dp)
    ) {
      Spacer(modifier = Modifier.height(16.dp))

      Material3SettingsGroup(
        scrollState = scrollState,
        title = "Personal Cloud",
        items =
          listOf(
            Material3SettingsItem(
              icon = painterResource(R.drawable.ic_navidrome_md3),
              title = { Text("Subsonic / Navidrome") },
              description = {
                Text(
                  if (navidromeConnected) "Connected: ${navidromeServer ?: ""} (${navidromeUser ?: ""})"
                  else "Stream lossless audio from your Subsonic/Navidrome server"
                )
              },
              trailingContent =
                if (navidromeConnected) {
                  {
                    Icon(
                      painter = painterResource(R.drawable.check),
                      contentDescription = "Connected",
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(20.dp)
                    )
                  }
                } else null,
              onClick = {
                if (navidromeConnected) {
                  navController.navigate("settings/navidrome_dashboard")
                } else {
                  navController.navigate("settings/navidrome_login")
                }
              }
            ),
            Material3SettingsItem(
              icon = painterResource(R.drawable.ic_jellyfin),
              title = { Text("Jellyfin") },
              description = {
                Text(
                  if (jellyfinConnected) "Connected: ${jellyfinServer ?: ""} (${jellyfinUser ?: ""})"
                  else "Direct bit-exact lossless streaming from Jellyfin media server"
                )
              },
              trailingContent =
                if (jellyfinConnected) {
                  {
                    Icon(
                      painter = painterResource(R.drawable.check),
                      contentDescription = "Connected",
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(20.dp)
                    )
                  }
                } else null,
              onClick = {
                if (jellyfinConnected) {
                  navController.navigate("settings/jellyfin_dashboard")
                } else {
                  navController.navigate("settings/jellyfin_login")
                }
              }
            )
          )
      )

      Spacer(modifier = Modifier.height(16.dp))

      Material3SettingsGroup(
        scrollState = scrollState,
        title = stringResource(R.string.integrations),
        items =
          listOf(
            Material3SettingsItem(
              isHighlighted = (highlightKey == "Spotify" || highlightKey == "Integrations" || highlightKey == stringResource(R.string.integrations)),
              icon = painterResource(R.drawable.ic_spotify),
              title = { Text("Spotify") },
              description = { Text("Connect Spotify for recommendations") },
              onClick = { navController.navigate("settings/spotify_import") }
            ),
            Material3SettingsItem(
              isHighlighted = (highlightKey == stringResource(R.string.discord)),
              icon = painterResource(R.drawable.discord),
              title = { Text(stringResource(R.string.discord)) },
              description = { Text(stringResource(R.string.discord_integration_desc)) },
              onClick = { navController.navigate("settings/discord") }
            ),
            Material3SettingsItem(
              isHighlighted = (highlightKey == stringResource(R.string.lastfm_integration)),
              icon = painterResource(R.drawable.ic_lastfm),
              title = { Text(stringResource(R.string.lastfm_integration)) },
              description = { Text(stringResource(R.string.lastfm_integration_desc)) },
              onClick = { navController.navigate("settings/lastfm") }
            )
          )
      )
    }

    if (showListenBrainzTokenEditor) {
      TextFieldDialog(
        initialTextFieldValue = TextFieldValue(listenBrainzToken),
        onDone = { data ->
          onListenBrainzTokenChange(data)
          showListenBrainzTokenEditor = false
        },
        onDismiss = { showListenBrainzTokenEditor = false },
        singleLine = true,
        maxLines = 1,
        isInputValid = { it.isNotEmpty() },
        extraContent = {
          InfoLabel(text = stringResource(R.string.listenbrainz_scrobbling_description))
        }
      )
    }

    Spacer(Modifier.height(100.dp))
    Spacer(
      Modifier.windowInsetsPadding(
        LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)
      )
    )
  }
}
