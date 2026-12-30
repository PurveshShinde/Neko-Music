package neko.music.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.datastore.preferences.core.edit
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.music.neko.utils.HapticType
import com.music.neko.utils.rememberHapticHelper
import com.music.innertube.YouTube
import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint
import com.valentinilk.shimmer.LocalShimmerTheme
import dagger.hilt.android.AndroidEntryPoint
import neko.music.app.ai.AiRecommendationHelper
import neko.music.app.constants.*
import neko.music.app.constants.AiRecommendationsKey
import neko.music.app.constants.AppBarHeight
import neko.music.app.constants.AppLanguageKey
import neko.music.app.constants.DarkModeKey
import neko.music.app.constants.DefaultOpenTabKey
import neko.music.app.constants.DisableScreenshotKey
import neko.music.app.constants.DynamicThemeKey
import neko.music.app.constants.EnableHighRefreshRateKey
import neko.music.app.constants.FloatingToolbarBottomPadding
import neko.music.app.constants.FloatingToolbarHorizontalPadding
import neko.music.app.constants.IsMonochromeThemeKey
import neko.music.app.constants.LastAiRecommendationUpdateDayKey
import neko.music.app.constants.LiquidGlassBlurRadiusKey
import neko.music.app.constants.LiquidGlassChromaticAberrationKey
import neko.music.app.constants.LiquidGlassDepthEffectKey
import neko.music.app.constants.LiquidGlassGlobalEnabledKey
import neko.music.app.constants.LiquidGlassLensAmountKey
import neko.music.app.constants.LiquidGlassLensHeightKey
import neko.music.app.constants.LiquidGlassMiniPlayerEnabledKey
import neko.music.app.constants.LiquidGlassNavBarEnabledKey
import neko.music.app.constants.LiquidGlassPlayerEnabledKey
import neko.music.app.constants.LiquidGlassSurfaceOpacityKey
import neko.music.app.constants.LiquidGlassSurfaceTintColorKey
import neko.music.app.constants.LiquidGlassTextColorKey
import neko.music.app.constants.LiquidGlassVibrancyKey
import neko.music.app.constants.ListenTogetherInTopBarKey
import neko.music.app.constants.ListenTogetherUsernameKey
import neko.music.app.constants.MiniPlayerBottomSpacing
import neko.music.app.constants.MiniPlayerHeight
import neko.music.app.constants.MusicFlowEnabledKey
import neko.music.app.constants.NavigationBarAnimationSpec
import neko.music.app.constants.NavigationBarHeight
import neko.music.app.constants.PauseListenHistoryKey
import neko.music.app.constants.PauseSearchHistoryKey
import neko.music.app.constants.PureBlackKey
import neko.music.app.constants.SYSTEM_DEFAULT
import neko.music.app.constants.SelectedThemeColorKey
import neko.music.app.constants.StopMusicOnTaskClearKey
import neko.music.app.constants.UseFloatingNavBarKey
import neko.music.app.constants.UseNewMiniPlayerDesignKey
import neko.music.app.db.MusicDatabase
import neko.music.app.db.entities.SearchHistory
import neko.music.app.echomusic.AudioDeviceBottomSheet
import neko.music.app.echomusic.UpdateNotificationHelper
import neko.music.app.echomusic.updater.checkForUpdate
import neko.music.app.echomusic.updater.getAutoUpdateCheckSetting
import neko.music.app.echomusic.updater.getUpdateNotificationsSetting
import neko.music.app.echomusic.updater.saveUpdateAvailableState
import neko.music.app.extensions.toEnum
import neko.music.app.models.toMediaMetadata
import neko.music.app.playback.DownloadUtil
import neko.music.app.playback.MusicService
import neko.music.app.playback.MusicService.MusicBinder
import neko.music.app.playback.PlayerConnection
import neko.music.app.playback.queues.ListQueue
import neko.music.app.playback.queues.YouTubeQueue
import neko.music.app.ui.component.*
import neko.music.app.ui.component.AppFloatingNavBar
import neko.music.app.ui.component.LocalAppBackdrop
import neko.music.app.ui.component.LocalGlassEffectConfig
import neko.music.app.ui.component.RingtoneTrimmerDialog
import neko.music.app.ui.component.backdrop.backdrops.layerBackdrop
import neko.music.app.ui.component.backdrop.backdrops.rememberLayerBackdrop
import neko.music.app.ui.component.floatingtabbar.rememberFloatingTabBarScrollConnection
import neko.music.app.ui.component.shimmer.getShimmerTheme
import neko.music.app.ui.seasonal.LocalSnowfallController
import neko.music.app.ui.seasonal.SeasonalSchedule
import neko.music.app.ui.seasonal.SnowfallConfig
import neko.music.app.ui.seasonal.SnowfallController
import neko.music.app.ui.seasonal.SnowfallOverlay
import neko.music.app.ui.seasonal.newyear.NewYearCelebrationController
import neko.music.app.ui.seasonal.newyear.NewYearPhase
import neko.music.app.ui.seasonal.newyear.ui.LocalNewYearController
import neko.music.app.ui.seasonal.newyear.ui.LocalNewYearDebugPersist
import neko.music.app.ui.seasonal.newyear.ui.NewYearCelebrationOverlay
import neko.music.app.ui.menu.YouTubeSongMenu
import neko.music.app.ui.player.BottomSheetPlayer
import neko.music.app.ui.screens.Screens
import neko.music.app.ui.screens.SettingDialoge
import neko.music.app.ui.screens.WelcomeDialog
import neko.music.app.ui.screens.navigationBuilder
import neko.music.app.ui.screens.settings.DarkMode
import neko.music.app.ui.screens.settings.NavigationTab
import neko.music.app.ui.screens.settings.RingtoneViewModel
import neko.music.app.ui.theme.ColorSaver
import neko.music.app.ui.theme.DefaultThemeColor
import neko.music.app.ui.theme.NekoMusicTheme
import neko.music.app.ui.theme.extractThemeColor
import neko.music.app.ui.utils.appBarScrollBehavior
import neko.music.app.ui.utils.resetHeightOffset
import neko.music.app.utils.SyncUtils
import neko.music.app.utils.dataStore
import neko.music.app.utils.get
import neko.music.app.utils.getCachedPreference
import neko.music.app.utils.onlinePlaylistRoute
import neko.music.app.utils.preloadPreferenceCache
import neko.music.app.utils.rememberEnumPreference
import neko.music.app.utils.rememberPreference
import neko.music.app.utils.reportException
import neko.music.app.utils.setAppLocale
import neko.music.app.utils.validOnlinePlaylistId
import neko.music.app.viewmodels.HomeViewModel
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.compose.OnParticleSystemUpdateListener
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import timber.log.Timber

val EmphasizedEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

@Suppress("DEPRECATION", "ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE")
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  companion object {
    private const val EXTRA_VOICE_REQUEST_HANDLED = "neko.music.voice_request_handled"
    const val ACTION_SEARCH = "neko.music.app.action.SEARCH"
    const val ACTION_LIBRARY = "neko.music.app.action.LIBRARY"
    const val ACTION_NOW_PLAYING = "neko.music.app.action.NOW_PLAYING"
    const val ACTION_QUEUE = "neko.music.app.action.QUEUE"
    const val ACTION_OUTPUT_SWITCHER = "neko.music.app.action.OUTPUT_SWITCHER"
    const val ACTION_SONG_OPTIONS = "neko.music.app.action.SONG_OPTIONS"
    const val ACTION_LYRICS = "neko.music.app.action.LYRICS"
    const val ACTION_MEDIA_OUTPUT = "com.android.settings.panel.action.MEDIA_OUTPUT"
    const val EXTRA_MEDIA_OUTPUT_PACKAGE_NAME = "com.android.settings.panel.extra.PACKAGE_NAME"
  }

  @Inject lateinit var database: MusicDatabase
  @Inject lateinit var localTasteEngine: neko.music.app.generate.LocalTasteEngine

  @Inject lateinit var downloadUtil: DownloadUtil

  @Inject lateinit var syncUtils: SyncUtils

  @Inject
  lateinit var listenTogetherManager: neko.music.app.listentogether.ListenTogetherManager
  private lateinit var navController: NavHostController
  private var pendingIntent: Intent? = null

  private var playerConnection by mutableStateOf<PlayerConnection?>(null)
  private var isServiceBound = false
  private var serviceConnectionRetryJob: kotlinx.coroutines.Job? = null

  /** Voice requests seen so far; only the latest one may start playback. */
  private var voiceRequestCount = 0

  private val serviceConnection =
    object : ServiceConnection {
      override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
        if (service is MusicBinder) {
          serviceConnectionRetryJob?.cancel()
          serviceConnectionRetryJob = null
          val isStarted =
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
          val existing = playerConnection
          if (existing != null && !existing.isDisposed && existing.service === service.service) {
            existing.setSponsorBlockPollingActive(isStarted)
            listenTogetherManager.setPlayerConnection(existing)
            return
          }
          try {
            existing?.dispose()
            val created =
              PlayerConnection(this@MainActivity, service, database, lifecycleScope).apply {
                setSponsorBlockPollingActive(isStarted)
              }
            playerConnection = created
            Timber.tag("MainActivity").d("PlayerConnection created successfully")

            listenTogetherManager.setPlayerConnection(created)
          } catch (e: Exception) {
            Timber.tag("MainActivity").e(e, "Failed to create PlayerConnection")

            serviceConnectionRetryJob =
              lifecycleScope.launch {
                delay(500)
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                  return@launch
                }
                try {
                  playerConnection?.dispose()
                  val retried =
                    PlayerConnection(this@MainActivity, service, database, lifecycleScope).apply {
                      setSponsorBlockPollingActive(true)
                    }
                  playerConnection = retried
                  listenTogetherManager.setPlayerConnection(retried)
                } catch (e2: Exception) {
                  Timber.tag("MainActivity").e(e2, "Failed to create PlayerConnection on retry")
                }
              }
          }
        }
      }

      override fun onServiceDisconnected(name: ComponentName?) {
        serviceConnectionRetryJob?.cancel()
        serviceConnectionRetryJob = null
        listenTogetherManager.setPlayerConnection(null)
        playerConnection?.dispose()
        playerConnection = null
      }
    }

  override fun onStart() {
    super.onStart()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      if (
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
      ) {
        ActivityCompat.requestPermissions(
          this,
          arrayOf(Manifest.permission.POST_NOTIFICATIONS),
          1000,
        )
      }
    }

    playerConnection?.setSponsorBlockPollingActive(true)
    if (!isServiceBound) {
      isServiceBound =
        bindService(Intent(this, MusicService::class.java), serviceConnection, BIND_AUTO_CREATE)
    }
  }

  override fun onResume() {
    super.onResume()
    lifecycleScope.launch(Dispatchers.IO) { downloadUtil.reconcileExternalDownloads() }
  }

  override fun onStop() {
    serviceConnectionRetryJob?.cancel()
    serviceConnectionRetryJob = null
    // Preserve playerConnection & ListenTogether across onStop/onStart so expanded player,
    // screen navigation state, and background sync stay intact; only pause UI-only polling.
    playerConnection?.setSponsorBlockPollingActive(false)
    if (isServiceBound) {
      try {
        unbindService(serviceConnection)
      } catch (e: IllegalArgumentException) {
        Timber.tag("MainActivity").w(e, "MusicService was not bound during onStop")
      } finally {
        isServiceBound = false
      }
    }
    super.onStop()
  }

  override fun onDestroy() {
    super.onDestroy()
    serviceConnectionRetryJob?.cancel()
    serviceConnectionRetryJob = null
    val wasPlaying = playerConnection?.isPlaying?.value == true
    listenTogetherManager.setPlayerConnection(null)
    playerConnection?.dispose()
    playerConnection = null
    if (dataStore.get(StopMusicOnTaskClearKey, false) && wasPlaying && isFinishing) {
      stopService(Intent(this, MusicService::class.java))
      playerConnection = null
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (::navController.isInitialized) {
      handleDeepLinkIntent(intent, navController)
      handleAssistantSearchIntent(intent, navController)
    } else {
      pendingIntent = intent
    }
  }

  private var isPlaying = false

  override fun startForegroundService(service: Intent): android.content.ComponentName? {
    return try {
      super.startForegroundService(service)
    } catch (e: Exception) {
      if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
          e is android.app.ForegroundServiceStartNotAllowedException
      ) {
        Timber.e(e, "Suppressed ForegroundServiceStartNotAllowedException in MainActivity")
        null
      } else {
        throw e
      }
    }
  }

  @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
  @OptIn(ExperimentalMaterial3Api::class)
  override fun onCreate(savedInstanceState: Bundle?) {
    val splashScreen = installSplashScreen()
    var keepSplashOnScreen = true
    var isFirstFrameRendered = false
    var areStartupPrefsWarmed = neko.music.app.utils.preferenceMemoryCache.isNotEmpty()
    splashScreen.setKeepOnScreenCondition {
      keepSplashOnScreen && (!areStartupPrefsWarmed || !isFirstFrameRendered)
    }
    // Hard cap ensures the native splash can never hang on slow storage or cold DataStore init.
    lifecycleScope.launch {
      delay(180L)
      keepSplashOnScreen = false
    }
    lifecycleScope.launch {
      withTimeoutOrNull(120L) {
        withContext(Dispatchers.IO) { preloadPreferenceCache(this@MainActivity) }
      }
      areStartupPrefsWarmed = true
    }
    super.onCreate(savedInstanceState)

    try {
      startService(Intent(this, neko.music.app.playback.MusicService::class.java))
    } catch (e: Exception) {
      timber.log.Timber.e(e, "Failed to pre-start MusicService for warmup")
    }

    window.decorView.layoutDirection = View.LAYOUT_DIRECTION_LTR
    WindowCompat.setDecorFitsSystemWindows(window, false)

    listenTogetherManager.initialize()

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      val locale =
        dataStore[AppLanguageKey]
          ?.takeUnless { it == SYSTEM_DEFAULT }
          ?.let { Locale.forLanguageTag(it) } ?: Locale.getDefault()
      setAppLocale(this, locale)
    }

    if (java.io.File(filesDir, "clear_export_state").exists()) {
      lifecycleScope.launch {
        dataStore.edit { preferences ->
          preferences.remove(neko.music.app.constants.ExportingSongIdsKey)
          preferences.remove(neko.music.app.constants.ExportedSongIdsKey)
          preferences.remove(neko.music.app.constants.ExportProgressKey)
        }
        java.io.File(filesDir, "clear_export_state").delete()
      }
    }

    lifecycleScope.launch {
      val aiRecommendationsEnabled =
        dataStore.data.map { it[AiRecommendationsKey] ?: false }.first()
      if (aiRecommendationsEnabled) {
        val lastUpdate = dataStore.data.map { it[LastAiRecommendationUpdateDayKey] ?: 0L }.first()
        val currentDay = System.currentTimeMillis() / (1000 * 60 * 60 * 24)
        if (lastUpdate != currentDay) {
          dataStore.edit { it[LastAiRecommendationUpdateDayKey] = currentDay }
          AiRecommendationHelper.generateRecommendations(this@MainActivity)
        }
      }

      dataStore.data
        .map {
          (try {
            it[DisableScreenshotKey]
          } catch (e: Exception) {
            null
          }) ?: false
        }
        .distinctUntilChanged()
        .collectLatest {
          if (it) {
            window.setFlags(
              WindowManager.LayoutParams.FLAG_SECURE,
              WindowManager.LayoutParams.FLAG_SECURE,
            )
          } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
          }
        }
    }

    lifecycleScope.launch {
      val aiRecommendationsEnabled =
        dataStore.data.map { it[AiRecommendationsKey] ?: false }.first()
      if (aiRecommendationsEnabled) {
        val lastUpdate = dataStore.data.map { it[LastAiRecommendationUpdateDayKey] ?: 0L }.first()
        val currentDay = System.currentTimeMillis() / (1000 * 60 * 60 * 24)
        if (lastUpdate != currentDay) {
          dataStore.edit { it[LastAiRecommendationUpdateDayKey] = currentDay }
          AiRecommendationHelper.generateRecommendations(this@MainActivity)
        }
      }

      dataStore.data
        .map {
          (try {
            it[AiRecommendationsKey]
          } catch (e: Exception) {
            null
          }) ?: false
        }
        .distinctUntilChanged()
        .collectLatest { enabled ->
          try {
            val workManager = androidx.work.WorkManager.getInstance(this@MainActivity)
            if (enabled) {
              val request =
                androidx.work
                  .PeriodicWorkRequestBuilder<neko.music.app.ai.AiRecommendationWorker>(
                    1,
                    java.util.concurrent.TimeUnit.DAYS,
                  )
                  .setConstraints(
                    androidx.work.Constraints.Builder()
                      .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                      .build()
                  )
                  .build()
              workManager.enqueueUniquePeriodicWork(
                "AiRecommendationWorker",
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                request,
              )
            } else {
              workManager.cancelUniqueWork("AiRecommendationWorker")
            }
          } catch (e: Exception) {
            Timber.e(e, "Failed to update AiRecommendationWorker schedule")
          }
        }
    }

    setContent {
      LaunchedEffect(Unit) {
        withFrameNanos { }
        isFirstFrameRendered = true
        keepSplashOnScreen = false
      }
      nekoMusicApp(
        playerConnection = playerConnection,
        database = database,
        downloadUtil = downloadUtil,
        syncUtils = syncUtils,
      )
    }
  }

  @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
  @OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  private fun nekoMusicApp(
    playerConnection: PlayerConnection?,
    database: MusicDatabase,
    downloadUtil: DownloadUtil,
    syncUtils: SyncUtils,
  ) {
    val enableDynamicTheme by rememberPreference(DynamicThemeKey, defaultValue = true)
    val enableHighRefreshRate by rememberPreference(EnableHighRefreshRateKey, defaultValue = true)
    /* Snowfall effect temporarily disabled (keep implementation intact to re-enable later).
    val defaultSnowfallActive = remember { SeasonalSchedule.isWinterSnowfallDefaultActive() }
    val seasonalSnowfallEnabled by
      rememberPreference(SeasonalSnowfallEnabledKey, defaultValue = defaultSnowfallActive)
    */
    /* Cat companion deferred to a future seasonal release.
    val seasonalCatVariantRaw by
      rememberPreference(
        SeasonalCatVariantKey,
        defaultValue = CatCompanionVariant.NONE.storageValue,
      )
    */
    /* Snowfall effect temporarily disabled.
    val snowfallController = remember {
      SnowfallController(initialConfig = SnowfallConfig(enabled = defaultSnowfallActive))
    }
    LaunchedEffect(seasonalSnowfallEnabled) {
      snowfallController.setEnabled(seasonalSnowfallEnabled)
    }
    */
    /* Cat companion deferred to a future seasonal release.
    LaunchedEffect(seasonalCatVariantRaw) {
      snowfallController.setCatVariant(CatCompanionVariant.fromStorage(seasonalCatVariantRaw))
    }
    */
    val context = LocalContext.current
    val newYearCelebratedYear by rememberPreference(NewYearCelebratedYearKey, defaultValue = 0)
    val persistNewYearDebugTarget: ((Long?) -> Unit)? =
      remember(context) {
        if (!BuildConfig.DEBUG) null
        else {
          { targetMs ->
            val prefs =
              context.getSharedPreferences("neko_newyear_debug", android.content.Context.MODE_PRIVATE)
            if (targetMs == null) {
              prefs.edit().remove("debug_target_ms").apply()
            } else {
              prefs.edit().putLong("debug_target_ms", targetMs).apply()
            }
          }
        }
      }
    val newYearController = remember {
      NewYearCelebrationController(
        onPersistCelebratedYear = { year ->
          lifecycleScope.launch {
            context.dataStore.edit { it[NewYearCelebratedYearKey] = year }
          }
        },
        onPersistDebugTarget = persistNewYearDebugTarget,
      )
    }
    LaunchedEffect(newYearCelebratedYear) {
      newYearController.setCelebratedYear(newYearCelebratedYear)
    }
    LaunchedEffect(Unit) {
      if (BuildConfig.DEBUG) {
        val prefs =
          context.getSharedPreferences("neko_newyear_debug", android.content.Context.MODE_PRIVATE)
        if (prefs.contains("debug_target_ms")) {
          // Switch back to the real Jan 1, 2027 target cleanly and clear any test-timer dismissal.
          prefs.edit().remove("debug_target_ms").apply()
          context.dataStore.edit { it[NewYearCelebratedYearKey] = 0 }
        }
      }
    }
    val newYearLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(newYearLifecycleOwner, newYearController, context) {
      val lifecycle = newYearLifecycleOwner.lifecycle
      newYearController.setScreenActive(
        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
      )
      val observer =
        androidx.lifecycle.LifecycleEventObserver { _, event ->
          when (event) {
            androidx.lifecycle.Lifecycle.Event.ON_START,
            androidx.lifecycle.Lifecycle.Event.ON_RESUME -> newYearController.setScreenActive(true)
            androidx.lifecycle.Lifecycle.Event.ON_STOP -> newYearController.setScreenActive(false)
            else -> Unit
          }
        }
      lifecycle.addObserver(observer)

      val timeReceiver =
        object : android.content.BroadcastReceiver() {
          override fun onReceive(ctx: android.content.Context?, i: Intent?) {
            newYearController.refreshFromClock()
          }
        }
      val filter =
        android.content.IntentFilter().apply {
          addAction(Intent.ACTION_TIME_CHANGED)
          addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
      ContextCompat.registerReceiver(
        context,
        timeReceiver,
        filter,
        ContextCompat.RECEIVER_NOT_EXPORTED,
      )

      onDispose {
        lifecycle.removeObserver(observer)
        runCatching { context.unregisterReceiver(timeReceiver) }
        newYearController.setScreenActive(false)
      }
    }
    val newYearUiState by newYearController.state.collectAsState()
    LaunchedEffect(newYearUiState.phase, newYearUiState.isScreenActive) {
      if (newYearUiState.phase == NewYearPhase.COUNTDOWN && newYearUiState.isScreenActive) {
        while (true) {
          newYearController.refreshFromClock()
          delay(250L)
        }
      }
    }
    var showUpdateDialog by remember { androidx.compose.runtime.mutableStateOf(false) }
    var availableUpdateVersion by remember { androidx.compose.runtime.mutableStateOf("") }
    var availableUpdateChangelog by remember {
      androidx.compose.runtime.mutableStateOf<
        List<neko.music.app.echomusic.updater.ChangelogSection>
      >(
        emptyList()
      )
    }
    var showWelcomeDialog by remember {
      androidx.compose.runtime.mutableStateOf(false)
    }
    var availableUpdateDescription by remember {
      androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    var availableUpdateApkUrl by remember {
      androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    var availableUpdateSize by remember {
      androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    var availableUpdateDownloadAssets by remember {
      androidx.compose.runtime.mutableStateOf<
        List<neko.music.app.echomusic.updater.ReleaseDownloadAsset>
      >(
        emptyList()
      )
    }
    var whatsNewInfo by remember {
      androidx.compose.runtime.mutableStateOf<neko.music.app.echomusic.updater.WhatsNewInfo?>(
        null
      )
    }

    LaunchedEffect(Unit) {
      val currentVersionName = BuildConfig.VERSION_NAME
      val currentVersionCode = BuildConfig.VERSION_CODE
      val lastSeenVersion =
        neko.music.app.echomusic.updater.getLastSeenChangelogVersion(context)
      val prefs = context.dataStore.data.first()
      val lastOpenedCode = prefs[neko.music.app.constants.LastOpenedVersionCodeKey] ?: -1

      // Distinguish Upgrade vs Fresh Install / Cleared Data without arbitrary timestamp thresholds:
      // 1. Definite upgrade via version tracking preferences recorded by v0.0.1:
      val isKnownUpgrade =
        (lastSeenVersion.isNotEmpty() && lastSeenVersion != currentVersionName) ||
          (lastOpenedCode in 1 until currentVersionCode)

      // 2. Fallback upgrade detection for existing installations where tracking keys were not recorded:
      // Checks whether pre-existing application state exists in DataStore from prior usage.
      // On a fresh installation or after "Clear Data", DataStore has 0 user preferences.
      // On an existing v0.0.1 installation, prior user preferences already exist in storage.
      val hasPriorPreferences = prefs.asMap().keys.any { key ->
        key.name != neko.music.app.constants.ForceOpusKey.name &&
          key.name != neko.music.app.constants.EnableCronetKey.name &&
          key.name != neko.music.app.constants.LastOpenedVersionCodeKey.name
      }
      val isUpgradeWithoutPrefs =
        (lastSeenVersion.isEmpty() && lastOpenedCode == -1) && hasPriorPreferences

      val isUpgrade = isKnownUpgrade || isUpgradeWithoutPrefs
      val isFreshInstallOrCleared = !isUpgrade && (lastSeenVersion.isEmpty() || lastOpenedCode == -1)

      if (isFreshInstallOrCleared) {
        // Fresh installation or data cleared: show welcome poster only; do not show changelog.
        showWelcomeDialog = true
        whatsNewInfo = null
        context.dataStore.edit { preferences ->
          preferences[neko.music.app.constants.ForceOpusKey] = true
          preferences[neko.music.app.constants.EnableCronetKey] = true
        }
        saveUpdateAvailableState(context, false)
      } else if (isUpgrade) {
        // Application update: show changelog for newly installed version only; do not show welcome poster.
        showWelcomeDialog = false
        context.dataStore.edit { preferences ->
          preferences[neko.music.app.constants.ForceOpusKey] = true
          preferences[neko.music.app.constants.EnableCronetKey] = true
        }
        saveUpdateAvailableState(context, false)

        val fetchedInfo = neko.music.app.echomusic.updater.fetchChangelogForVersion(currentVersionName)
          ?: neko.music.app.echomusic.updater.getLocalChangelogFallback(currentVersionName)
        whatsNewInfo = fetchedInfo

        if (fetchedInfo == null) {
          neko.music.app.echomusic.updater.saveLastSeenChangelogVersion(context, currentVersionName)
          context.dataStore.edit {
            it[neko.music.app.constants.LastOpenedVersionCodeKey] = currentVersionCode
          }
        }
      } else {
        // Normal launch: already processed version; direct to app.
        showWelcomeDialog = false
        whatsNewInfo = null
      }
    }

    LaunchedEffect(Unit) {
      if (neko.music.app.config.NekoUpdateConfig.isConfigured && getAutoUpdateCheckSetting(context)) {
        delay(2000L)
        checkForUpdate(
          context = context,
          onSuccess = { latestVersion, isAvailable, changelog, size, _, description, _, apkUrl, downloadAssets ->
            val currentVersion = BuildConfig.VERSION_NAME
            Log.d(
              "UpdateCheck",
              "Startup check success. Latest: $latestVersion, Current: $currentVersion, isAvailable: $isAvailable",
            )
            saveUpdateAvailableState(context, isAvailable)

            if (isAvailable) {
              val dismissedVersion =
                neko.music.app.echomusic.updater.getDismissedUpdateVersion(context)
              if (
                neko.music.app.config.NekoUpdateConfig.shouldShowUpdatePrompt(
                  currentVersion = currentVersion,
                  latestVersion = latestVersion,
                  dismissedVersion = dismissedVersion,
                )
              ) {
                availableUpdateVersion = latestVersion
                availableUpdateChangelog = changelog
                availableUpdateDescription = description
                availableUpdateSize = size
                availableUpdateApkUrl = apkUrl
                availableUpdateDownloadAssets = downloadAssets
                showUpdateDialog = true
              }
            }

            if (isAvailable && getUpdateNotificationsSetting(context)) {
              Log.d("UpdateCheck", "Posting update notification for $latestVersion")
              UpdateNotificationHelper.showUpdateNotification(context, latestVersion)
            }
          },
          onError = { Log.e("UpdateCheck", "Startup check failed") },
        )
      }
    }


    LaunchedEffect(enableHighRefreshRate) {
      val window = this@MainActivity.window
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val layoutParams = window.attributes
        if (enableHighRefreshRate) {
          layoutParams.preferredDisplayModeId = 0
        } else {
          val modes = window.windowManager.defaultDisplay.supportedModes
          val mode60 =
            modes.firstOrNull { kotlin.math.abs(it.refreshRate - 60f) < 1f }
              ?: modes.minByOrNull { kotlin.math.abs(it.refreshRate - 60f) }

          if (mode60 != null) {
            layoutParams.preferredDisplayModeId = mode60.modeId
          }
        }
        window.attributes = layoutParams
      } else {
        val params = window.attributes
        if (enableHighRefreshRate) {
          params.preferredRefreshRate = 0f
        } else {
          params.preferredRefreshRate = 60f
        }
        window.attributes = params
      }
    }

    val darkTheme by rememberEnumPreference(DarkModeKey, defaultValue = DarkMode.AUTO)
    val isSystemInDarkTheme = isSystemInDarkTheme()
    val useDarkTheme =
      remember(darkTheme, isSystemInDarkTheme) {
        if (darkTheme == DarkMode.AUTO) isSystemInDarkTheme else darkTheme == DarkMode.ON
      }

    LaunchedEffect(useDarkTheme) {
      setSystemBarAppearance(useDarkTheme)
      /* snowfallController.setDarkTheme(useDarkTheme) */
    }

    val pureBlackEnabled by rememberPreference(PureBlackKey, defaultValue = false)
    val pureBlack = remember(pureBlackEnabled, useDarkTheme) { pureBlackEnabled && useDarkTheme }
    val isMonochrome by rememberPreference(IsMonochromeThemeKey, defaultValue = false)

    val (selectedThemeColorInt) =
      rememberPreference(SelectedThemeColorKey, defaultValue = DefaultThemeColor.toArgb())
    val selectedThemeColor = Color(selectedThemeColorInt)

    var themeColor by
      rememberSaveable(stateSaver = ColorSaver) { mutableStateOf(selectedThemeColor) }

    LaunchedEffect(selectedThemeColor) {
      if (!enableDynamicTheme) {
        themeColor = selectedThemeColor
      }
    }

    LaunchedEffect(playerConnection, enableDynamicTheme, selectedThemeColor) {
      val playerConnection = playerConnection
      if (!enableDynamicTheme || playerConnection == null) {
        themeColor = selectedThemeColor
        return@LaunchedEffect
      }

      playerConnection.service.currentMediaMetadata.collectLatest { song ->
        if (song?.thumbnailUrl != null) {
          withContext(Dispatchers.IO) {
            try {
              val result =
                imageLoader.execute(
                  ImageRequest.Builder(this@MainActivity)
                    .data(song.thumbnailUrl)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .networkCachePolicy(CachePolicy.ENABLED)
                    .crossfade(false)
                    .build()
                )
              themeColor = result.image?.toBitmap()?.extractThemeColor() ?: selectedThemeColor
            } catch (e: Exception) {

              themeColor = selectedThemeColor
            }
          }
        } else {
          themeColor = selectedThemeColor
        }
      }
    }

    NekoMusicTheme(
      darkTheme = useDarkTheme,
      pureBlack = pureBlack,
      isMonochrome = isMonochrome,
      themeColor = themeColor,
    ) {
      val hapticHelper = rememberHapticHelper()

      if (showUpdateDialog && whatsNewInfo == null && !showWelcomeDialog) {
        neko.music.app.echomusic.component.UpdateAvailableDialog(
          version = availableUpdateVersion,
          changelog = availableUpdateChangelog,
          description = availableUpdateDescription,
          apkUrl = availableUpdateApkUrl,
          fileSize = availableUpdateSize,
          downloadAssets = availableUpdateDownloadAssets,
          onDismiss = {
            neko.music.app.echomusic.updater.saveDismissedUpdateVersion(
              context,
              availableUpdateVersion,
            )
            showUpdateDialog = false
          },
        )
      }

      whatsNewInfo?.let { info ->
        if (!showWelcomeDialog) {
          neko.music.app.echomusic.updater.WhatsNewDialog(
            version = BuildConfig.VERSION_NAME,
            info = info,
            onDismiss = {
              neko.music.app.echomusic.updater.saveLastSeenChangelogVersion(
                context,
                BuildConfig.VERSION_NAME,
              )
              lifecycleScope.launch {
                context.dataStore.edit {
                  it[neko.music.app.constants.LastOpenedVersionCodeKey] =
                    BuildConfig.VERSION_CODE
                }
              }
              whatsNewInfo = null
            },
          )
        }
      }

      if (showWelcomeDialog && whatsNewInfo == null) {
        WelcomeDialog(
          onDismissRequest = {
            showWelcomeDialog = false
            neko.music.app.echomusic.updater.saveLastSeenChangelogVersion(
              context,
              BuildConfig.VERSION_NAME,
            )
            lifecycleScope.launch {
              context.dataStore.edit {
                it[neko.music.app.constants.LastOpenedVersionCodeKey] =
                  BuildConfig.VERSION_CODE
              }
            }
          }
        )
      }
      BoxWithConstraints(
        modifier =
          Modifier.fillMaxSize()
            .background(if (pureBlack) Color.Black else MaterialTheme.colorScheme.surface)
            .pointerInput(hapticHelper) {
              if (hapticHelper.masterEnabled && hapticHelper.clickEnabled) {
                awaitPointerEventScope {
                  while (true) {
                    val event =
                      awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (event.changes.any { it.changedToDown() }) {
                      hapticHelper.performHaptic(HapticType.CLICK)
                    }
                  }
                }
              }
            }
      ) {
        val focusManager = LocalFocusManager.current
        val density = LocalDensity.current
        val configuration = LocalWindowInfo.current
        val cutoutInsets = WindowInsets.displayCutout
        val windowsInsets = WindowInsets.systemBars
        val bottomInset = with(density) { windowsInsets.getBottom(density).toDp() }
        val bottomInsetDp = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

        val navController = rememberNavController()
        val blockedArtists by
          dataStore.data
            .map { it[BlockedArtistsKey] ?: emptySet() }
            .collectAsState(initial = emptySet())
        LaunchedEffect(blockedArtists) {
          com.music.innertube.YouTube.blockedArtists = blockedArtists
        }
        val dislikedSongs by
          dataStore.data
            .map { it[DislikedSongsKey] ?: emptySet() }
            .collectAsState(initial = emptySet())
        LaunchedEffect(dislikedSongs) {
          com.music.innertube.YouTube.dislikedSongs = dislikedSongs
        }
        val homeViewModel: HomeViewModel = hiltViewModel()
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val onRailSearchLongClick: () -> Unit =
          remember(navController) {
            {} // User requested to disable opening the recognize music page on long press
          }

        val (previousTab, setPreviousTab) = rememberSaveable { mutableStateOf("home") }

        val (listenTogetherInTopBar) =
          rememberPreference(ListenTogetherInTopBarKey, defaultValue = true)
        val navigationItems =
          remember(listenTogetherInTopBar) {
            if (listenTogetherInTopBar) {
              Screens.MainScreens.filter { it != Screens.ListenTogether }
            } else {
              Screens.MainScreens
            }
          }
        val (useNewMiniPlayerDesign) =
          rememberPreference(UseNewMiniPlayerDesignKey, defaultValue = true)
        val (musicFlowEnabled) = rememberPreference(MusicFlowEnabledKey, defaultValue = true)
        val tabOpenedFromShortcut = remember {
          when (intent?.action) {
            ACTION_SEARCH -> NavigationTab.LIBRARY
            ACTION_LIBRARY -> NavigationTab.SEARCH
            else -> null
          }
        }
        val defaultOpenTab = remember {
          (getCachedPreference(DefaultOpenTabKey) ?: dataStore[DefaultOpenTabKey])
            .toEnum(defaultValue = NavigationTab.HOME)
        }
        val startScreen =
          remember(tabOpenedFromShortcut, defaultOpenTab) {
            when (tabOpenedFromShortcut ?: defaultOpenTab) {
              NavigationTab.HOME -> Screens.Home
              NavigationTab.LIBRARY -> Screens.Library
              else -> Screens.Home
            }
          }

        val topLevelScreens = remember {
          listOf(
            Screens.Home.route,
            Screens.Podcasts.route,
            Screens.Library.route,
            Screens.ListenTogether.route,
            "settings",
          )
        }

        val (query, onQueryChange) =
          rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }

        val onSearch: (String) -> Unit = remember {
          { searchQuery ->
            if (searchQuery.isNotEmpty()) {
              navController.navigate("search/${URLEncoder.encode(searchQuery, "UTF-8")}")

              if (dataStore[PauseSearchHistoryKey] != true) {
                lifecycleScope.launch(Dispatchers.IO) {
                  database.query { insert(SearchHistory(query = searchQuery)) }
                }
              }
            }
          }
        }

        val currentRoute by remember { derivedStateOf { navBackStackEntry?.destination?.route } }
        val effectiveRoute = currentRoute ?: startScreen.route

        val inSearchScreen by remember {
          derivedStateOf { currentRoute?.startsWith("search/") == true }
        }
        val navigationItemRoutes =
          remember(navigationItems) { navigationItems.map { it.route }.toSet() }

        val shouldShowNavigationBar =
          remember(currentRoute, navigationItemRoutes) {
            currentRoute == null ||
              navigationItemRoutes.contains(currentRoute) ||
              currentRoute!!.startsWith("search/") ||
              currentRoute!!.startsWith("album/") ||
              currentRoute!!.startsWith("online_playlist/") ||
              currentRoute!!.startsWith("local_playlist/") ||
              currentRoute!!.startsWith("spotify_playlist/") ||
              currentRoute!!.startsWith("artist/")
          }

        // Unified floating pill navigation toolbar across both portrait and landscape views
        val showRail = false

        val navPadding =
          if (shouldShowNavigationBar && !showRail) {
            NavigationBarHeight + FloatingToolbarBottomPadding
          } else {
            0.dp
          }

        val navigationBarHeight by
          animateDpAsState(
            targetValue = if (shouldShowNavigationBar && !showRail) NavigationBarHeight else 0.dp,
            animationSpec = NavigationBarAnimationSpec,
            label = "navBarHeight",
          )

        val (useFloatingNavBar) = rememberPreference(UseFloatingNavBarKey, defaultValue = false)
        val floatingNavBarScrollConnection = rememberFloatingTabBarScrollConnection()

        val playerBottomSheetState =
          rememberBottomSheetState(
            dismissedBound = 0.dp,
            collapsedBound =
              if (useFloatingNavBar && !showRail && shouldShowNavigationBar) {
                0.dp
              } else {
                bottomInset +
                  (if (!showRail && shouldShowNavigationBar) navPadding else 0.dp) +
                  (if (useNewMiniPlayerDesign) MiniPlayerBottomSpacing else 0.dp) +
                  MiniPlayerHeight
              },
            expandedBound = maxHeight,
          )

        var expandQueueRequested by remember { mutableStateOf(false) }
        var showPlayerMenuRequested by remember { mutableStateOf(false) }
        var showAudioDeviceBottomSheet by remember { mutableStateOf(false) }
        var showLyricsRequested by remember { mutableStateOf(false) }

        val handleWidgetAction: (Intent) -> Unit = remember {
          { targetIntent ->
            when (targetIntent.action) {
              ACTION_NOW_PLAYING -> {
                playerBottomSheetState.expandSoft()
              }
              ACTION_QUEUE -> {
                playerBottomSheetState.expandSoft()
                expandQueueRequested = true
              }
              ACTION_SONG_OPTIONS -> {
                playerBottomSheetState.expandSoft()
                showPlayerMenuRequested = true
              }
              ACTION_OUTPUT_SWITCHER -> {
                var launchedSystemPanel = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                  try {
                    val panelIntent =
                      Intent(ACTION_MEDIA_OUTPUT).apply {
                        putExtra(EXTRA_MEDIA_OUTPUT_PACKAGE_NAME, packageName)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                      }
                    if (packageManager.resolveActivity(panelIntent, 0) != null) {
                      startActivity(panelIntent)
                      launchedSystemPanel = true
                    }
                  } catch (_: Exception) {}
                }
                if (!launchedSystemPanel) {
                  showAudioDeviceBottomSheet = true
                }
              }
              ACTION_LYRICS -> {
                playerBottomSheetState.expandSoft()
                showLyricsRequested = true
              }
            }
          }
        }

        val onShuffleClick: (() -> Unit)? =
          remember(playerConnection, playerBottomSheetState) {
            playerConnection?.let { connection ->
              {
                if (playerBottomSheetState.isExpanded) {
                  playerBottomSheetState.collapseSoft()
                }
                connection.player.shuffleModeEnabled = !connection.player.shuffleModeEnabled
              }
            }
          }
        val shuffleEnabled by
          playerConnection?.shuffleModeEnabled?.collectAsState()
            ?: remember { mutableStateOf(false) }

        val mediaMetadata by
          playerConnection?.mediaMetadata?.collectAsState() ?: remember { mutableStateOf(null) }
        val hasDockedPlayerAccessory =
          useFloatingNavBar && mediaMetadata != null && !showRail && shouldShowNavigationBar

        val playerAwareWindowInsets =
          remember(
            bottomInset,
            shouldShowNavigationBar,
            playerBottomSheetState.isDismissed,
            showRail,
            hasDockedPlayerAccessory,
          ) {
            var bottom = bottomInset
            if (shouldShowNavigationBar && !showRail) {
              bottom += NavigationBarHeight
            }
            if (!playerBottomSheetState.isDismissed || hasDockedPlayerAccessory)
              bottom += MiniPlayerHeight
            windowsInsets
              .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
              .add(WindowInsets(top = AppBarHeight, bottom = bottom))
          }
        appBarScrollBehavior(
          canScroll = {
            !inSearchScreen &&
              (playerBottomSheetState.isCollapsed || playerBottomSheetState.isDismissed)
          }
        )

        val topAppBarScrollBehavior =
          appBarScrollBehavior(
            canScroll = {
              !inSearchScreen &&
                (playerBottomSheetState.isCollapsed || playerBottomSheetState.isDismissed)
            }
          )

        LaunchedEffect(navBackStackEntry) {
          if (inSearchScreen) {
            val searchQuery =
              withContext(Dispatchers.IO) {
                val rawQuery = navBackStackEntry?.arguments?.getString("query")!!
                try {
                  URLDecoder.decode(rawQuery, "UTF-8")
                } catch (e: IllegalArgumentException) {
                  rawQuery
                }
              }
            onQueryChange(TextFieldValue(searchQuery, TextRange(searchQuery.length)))
          } else if (
            navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route }
          ) {
            onQueryChange(TextFieldValue())
          }

          if (navigationItems.fastAny { it.route == navBackStackEntry?.destination?.route }) {
            if (navigationItems.fastAny { it.route == previousTab }) {
              topAppBarScrollBehavior.state.resetHeightOffset()
            }
          }

          topAppBarScrollBehavior.state.resetHeightOffset()

          navController.currentBackStackEntry?.destination?.route?.let { setPreviousTab(it) }
        }

        LaunchedEffect(mediaMetadata) {
          if (mediaMetadata == null) {
            if (!playerBottomSheetState.isDismissed) {
              playerBottomSheetState.dismiss()
            }
          } else {
            if (playerBottomSheetState.isDismissed) {
              playerBottomSheetState.collapseSoft()
            }
          }
        }

        val isListenTogetherScreen =
          effectiveRoute == Screens.ListenTogether.route ||
            effectiveRoute == "listen_together_from_topbar"
        val shouldShowTopBar =
          remember(effectiveRoute, listenTogetherInTopBar, topLevelScreens) {
            effectiveRoute in topLevelScreens &&
              effectiveRoute != "settings" &&
              !(isListenTogetherScreen && listenTogetherInTopBar)
          }

        val coroutineScope = rememberCoroutineScope()
        var sharedSong: SongItem? by remember { mutableStateOf(null) }
        val snackbarHostState = remember { SnackbarHostState() }
        var showSettingDialoge by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
          val activeIntent = pendingIntent ?: intent
          if (activeIntent != null) {
            handleWidgetAction(activeIntent)
          }
          if (pendingIntent != null) {
            handleDeepLinkIntent(pendingIntent!!, navController)
            handleAssistantSearchIntent(pendingIntent!!, navController)
            pendingIntent = null
          } else if (
            intent != null &&
              (intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_SEND)
          ) {
            handleDeepLinkIntent(intent, navController)
          } else if (
            intent != null &&
              intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
          ) {
            handleAssistantSearchIntent(intent, navController)
          }
        }

        DisposableEffect(Unit) {
          val listener =
            Consumer<Intent> { newIntent ->
              handleWidgetAction(newIntent)
              if (
                newIntent.action == Intent.ACTION_VIEW || newIntent.action == Intent.ACTION_SEND
              ) {
                handleDeepLinkIntent(newIntent, navController)
              } else if (
                newIntent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
              ) {
                handleAssistantSearchIntent(newIntent, navController)
              }
            }

          addOnNewIntentListener(listener)
          onDispose { removeOnNewIntentListener(listener) }
        }

        val currentTitle =
          when (effectiveRoute) {
            Screens.Home.route -> "Neko Music"
            Screens.Search.route -> stringResource(R.string.search)
            Screens.Podcasts.route -> stringResource(R.string.filter_podcasts)
            Screens.Library.route -> stringResource(R.string.filter_library)
            Screens.ListenTogether.route -> stringResource(R.string.together)
            else -> ""
          }

        val pauseListenHistory by rememberPreference(PauseListenHistoryKey, defaultValue = false)
        val eventCount by database.eventCount().collectAsState(initial = 0)
        val showHistoryButton =
          remember(pauseListenHistory, eventCount) { !(pauseListenHistory && eventCount == 0) }

        val baseBg = if (pureBlack) Color.Black else MaterialTheme.colorScheme.surfaceContainer

        val (liquidGlassGlobalEnabled) =
          rememberPreference(LiquidGlassGlobalEnabledKey, defaultValue = false)
        val (liquidGlassVibrancy) = rememberPreference(LiquidGlassVibrancyKey, defaultValue = 1f)
        val (liquidGlassBlurRadius) =
          rememberPreference(LiquidGlassBlurRadiusKey, defaultValue = 8f)
        val (liquidGlassLensHeight) =
          rememberPreference(LiquidGlassLensHeightKey, defaultValue = 0.5f)
        val (liquidGlassLensAmount) =
          rememberPreference(LiquidGlassLensAmountKey, defaultValue = 0.5f)
        val (liquidGlassChromaticAberration) =
          rememberPreference(LiquidGlassChromaticAberrationKey, defaultValue = true)
        val (liquidGlassDepthEffect) =
          rememberPreference(LiquidGlassDepthEffectKey, defaultValue = true)
        val (liquidGlassSurfaceTintColorInt) =
          rememberPreference(LiquidGlassSurfaceTintColorKey, defaultValue = 0)
        val (liquidGlassSurfaceOpacity) =
          rememberPreference(LiquidGlassSurfaceOpacityKey, defaultValue = 0.4f)
        val (liquidGlassTextColorInt) =
          rememberPreference(LiquidGlassTextColorKey, defaultValue = 0)
        val (liquidGlassPlayerEnabled) =
          rememberPreference(LiquidGlassPlayerEnabledKey, defaultValue = true)
        val (liquidGlassMiniPlayerEnabled) =
          rememberPreference(LiquidGlassMiniPlayerEnabledKey, defaultValue = true)
        val (liquidGlassNavBarEnabled) =
          rememberPreference(LiquidGlassNavBarEnabledKey, defaultValue = true)

        val glassEffectConfig =
          remember(
            liquidGlassGlobalEnabled,
            useFloatingNavBar,
            liquidGlassVibrancy,
            liquidGlassBlurRadius,
            liquidGlassLensHeight,
            liquidGlassLensAmount,
            liquidGlassChromaticAberration,
            liquidGlassDepthEffect,
            liquidGlassSurfaceTintColorInt,
            liquidGlassSurfaceOpacity,
            liquidGlassTextColorInt,
            liquidGlassPlayerEnabled,
            liquidGlassMiniPlayerEnabled,
            liquidGlassNavBarEnabled,
          ) {
            GlassEffectConfig(
              globalEnabled = liquidGlassGlobalEnabled,
              vibrancy = liquidGlassVibrancy,
              blurRadius = liquidGlassBlurRadius,
              lensHeight = liquidGlassLensHeight,
              lensAmount = liquidGlassLensAmount,
              chromaticAberration = liquidGlassChromaticAberration,
              depthEffect = liquidGlassDepthEffect,
              surfaceTintColor =
                if (liquidGlassSurfaceTintColorInt == 0) Color.Unspecified
                else Color(liquidGlassSurfaceTintColorInt),
              surfaceOpacity = liquidGlassSurfaceOpacity,
              textColor =
                if (liquidGlassTextColorInt == 0) Color.Unspecified
                else Color(liquidGlassTextColorInt),
              playerEnabled = liquidGlassPlayerEnabled,
              miniPlayerEnabled = liquidGlassMiniPlayerEnabled,
              navBarEnabled = liquidGlassNavBarEnabled,
            )
          }

        val appBackdrop = rememberLayerBackdrop {
          drawRect(baseBg)
          drawContent()
        }

        val ringtoneViewModel: RingtoneViewModel = viewModel()
        val ringtoneUiState by ringtoneViewModel.uiState.collectAsState()

        val customHapticFeedback =
          remember(hapticHelper) {
            object : androidx.compose.ui.hapticfeedback.HapticFeedback {
              override fun performHapticFeedback(
                hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType
              ) {
                when (hapticFeedbackType) {
                  androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress ->
                    hapticHelper.performHaptic(HapticType.LONG_PRESS)
                  androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove -> {
                    // Do not invoke hapticHelper for TextHandleMove
                  }
                  else -> hapticHelper.performHaptic(HapticType.CLICK)
                }
              }
            }
          }

        val expandPlayer =
          remember(playerBottomSheetState) { { playerBottomSheetState.expandSoft() } }
        CompositionLocalProvider(
          LocalHapticFeedback provides customHapticFeedback,
          LocalGlassEffectConfig provides glassEffectConfig,
          LocalAppBackdrop provides appBackdrop,
          LocalRingtoneViewModel provides ringtoneViewModel,
          LocalDatabase provides database,
          LocalContentColor provides
            if (pureBlack) Color.White else contentColorFor(MaterialTheme.colorScheme.surface),
          LocalPlayerConnection provides playerConnection,
          LocalPlayerAwareWindowInsets provides playerAwareWindowInsets,
          LocalDownloadUtil provides downloadUtil,
          LocalShimmerTheme provides getShimmerTheme(),
          LocalSyncUtils provides syncUtils,
          LocalListenTogetherManager provides listenTogetherManager,
          LocalExpandPlayer provides expandPlayer,
          /* LocalSnowfallController provides snowfallController, */
          LocalNewYearController provides newYearController,
          LocalNewYearDebugPersist provides persistNewYearDebugTarget,
        ) {
          /* Snowfall capsule tracking temporarily disabled.
          val isInSettingsOrModal =
            showSettingDialoge ||
              currentRoute == "settings" ||
              currentRoute?.startsWith("settings") == true ||
              currentRoute == "ambient_settings" ||
              currentRoute == "blocked_artists" ||
              currentRoute == "disliked_songs" ||
              currentRoute == "update" ||
              currentRoute == "equalizer" ||
              currentRoute == "login"
          val areCapsulesVisible =
            !newYearUiState.showCelebrationOverlay &&
              !isInSettingsOrModal &&
              !showRail &&
              playerBottomSheetState.progress < 0.05f &&
              shouldShowNavigationBar &&
              currentRoute != "listen_together/chat" &&
              currentRoute != "ambient_mode" &&
              currentRoute != "music_flow" &&
              currentRoute != "uptime" &&
              currentRoute != "wrapped"
          LaunchedEffect(areCapsulesVisible) {
            snowfallController.setCapsulesVisible(areCapsulesVisible)
          }
          */
          Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
              AnimatedVisibility(
                visible = shouldShowTopBar,
                enter = fadeIn(animationSpec = tween(durationMillis = 300)),
                exit = fadeOut(animationSpec = tween(durationMillis = 200)),
              ) {
                Row {
                  TopAppBar(
                    title = {
                      Text(
                        text = currentTitle,
                        style =
                          MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.sp,
                          ),
                      )
                    },
                    actions = {
                      if (showHistoryButton) {
                        IconButton(onClick = { navController.navigate("history") }) {
                          Icon(
                            painter = painterResource(R.drawable.music_history),
                            contentDescription = stringResource(R.string.history),
                          )
                        }
                      }
                      IconButton(onClick = { navController.navigate("stats") }) {
                        Icon(
                          painter = painterResource(R.drawable.stats),
                          contentDescription = stringResource(R.string.stats),
                        )
                      }
                      if (listenTogetherInTopBar) {
                        IconButton(
                          onClick = { navController.navigate("listen_together_from_topbar") }
                        ) {
                          Icon(
                            painter = painterResource(R.drawable.group_outlined),
                            contentDescription = stringResource(R.string.together),
                          )
                        }
                      }
                      IconButton(onClick = { showSettingDialoge = true }) {
                        val profileRingTransition =
                          rememberInfiniteTransition(label = "TopBarProfileRing")
                        val profileRingAngle by
                          profileRingTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec =
                              infiniteRepeatable(
                                animation = tween(12000, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart,
                              ),
                            label = "profileRingAngle",
                          )
                        val profileRingAlpha by
                          profileRingTransition.animateFloat(
                            initialValue = 0.65f,
                            targetValue = 1f,
                            animationSpec =
                              infiniteRepeatable(
                                animation = tween(2400, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse,
                              ),
                            label = "profileRingAlpha",
                          )
                        Box(
                          modifier = Modifier.size(34.dp),
                          contentAlignment = Alignment.Center,
                        ) {
                          // Light Red Story / Wrapped Ring with slight gentle animation
                          Box(
                            modifier =
                              Modifier.fillMaxSize()
                                .rotate(profileRingAngle)
                                .border(
                                  width = 2.dp,
                                  brush =
                                    Brush.sweepGradient(
                                      listOf(
                                        Color(0xFFFF5252).copy(alpha = profileRingAlpha),
                                        Color(0xFFFF7A8A).copy(alpha = profileRingAlpha * 0.85f),
                                        Color(0xFFFF8E9E).copy(alpha = profileRingAlpha),
                                        Color(0xFFFF6B6B).copy(alpha = profileRingAlpha * 0.9f),
                                        Color(0xFFFF5252).copy(alpha = profileRingAlpha),
                                      )
                                    ),
                                  shape = CircleShape,
                                )
                          )
                          Icon(
                            painter = painterResource(R.drawable.settings),
                            contentDescription = stringResource(R.string.settings),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                          )
                        }
                      }
                    },
                    scrollBehavior = topAppBarScrollBehavior,
                    colors =
                      TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                      ),
                    windowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Top),
                    modifier =
                      Modifier.windowInsetsPadding(
                        if (showRail) {
                          WindowInsets(left = NavigationBarHeight)
                            .add(cutoutInsets.only(WindowInsetsSides.Start))
                        } else {
                          cutoutInsets.only(WindowInsetsSides.Start + WindowInsetsSides.End)
                        }
                      ),
                  )
                }
              }
            },
            bottomBar = {
              val onNavItemClick: (Screens, Boolean) -> Unit =
                remember(
                  navController,
                  coroutineScope,
                  topAppBarScrollBehavior,
                  playerBottomSheetState,
                ) {
                  { screen: Screens, isSelected: Boolean ->
                    if (playerBottomSheetState.isExpanded) {
                      playerBottomSheetState.collapseSoft()
                    }

                    if (isSelected) {
                      navController.currentBackStackEntry
                        ?.savedStateHandle
                        ?.set("scrollToTop", true)
                      coroutineScope.launch { topAppBarScrollBehavior.state.resetHeightOffset() }
                    } else {
                      navController.navigate(screen.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                      }
                    }
                  }
                }

              if (
                !showRail &&
                  currentRoute != "update" &&
                  currentRoute != "listen_together/chat" &&
                  currentRoute != "ambient_mode" &&
                  currentRoute != "music_flow" &&
                  currentRoute != "uptime" &&
                  currentRoute != "wrapped" &&
                  currentRoute?.startsWith("settings") != true
              ) {
                Box {
                  BottomSheetPlayer(
                    state = playerBottomSheetState,
                    navController = navController,
                    pureBlack = pureBlack,
                    expandQueueRequested = expandQueueRequested,
                    onQueueExpanded = { expandQueueRequested = false },
                    showPlayerMenuRequested = showPlayerMenuRequested,
                    onPlayerMenuShown = { showPlayerMenuRequested = false },
                    showLyricsRequested = showLyricsRequested,
                    onLyricsShown = { showLyricsRequested = false },
                  )

                  val navSlideDistance =
                    bottomInset + FloatingToolbarBottomPadding + NavigationBarHeight

                  val navOffsetY =
                    if (navigationBarHeight == 0.dp) {
                      navSlideDistance
                    } else {
                      val slideOffset =
                        navSlideDistance * playerBottomSheetState.progress.coerceIn(0f, 1f)
                      val hideOffset =
                        navSlideDistance *
                          (1 -
                            navigationBarHeight.coerceAtMost(NavigationBarHeight) /
                              NavigationBarHeight)
                      slideOffset + hideOffset
                    }

                  if (useFloatingNavBar) {
                    AppFloatingNavBar(
                      navigationItems = navigationItems,
                      currentRoute = currentRoute,
                      onItemClick = onNavItemClick,
                      scrollConnection = floatingNavBarScrollConnection,
                      pureBlack = pureBlack,
                      showPlayerAccessory = hasDockedPlayerAccessory,
                      onAccessoryClick = { playerBottomSheetState.expandSoft() },
                      onSearchLongClick = onRailSearchLongClick,
                      modifier =
                        Modifier.align(Alignment.BottomCenter)
                          .padding(horizontal = 16.dp)
                          .padding(bottom = bottomInset + 8.dp)
                          .graphicsLayer {
                            val hiddenOffset = size.height + (bottomInset + 8.dp).toPx()
                            val navBarHeightPx = navigationBarHeight.toPx()
                            translationY =
                              if (navBarHeightPx == 0f) {
                                hiddenOffset
                              } else {
                                val progress = playerBottomSheetState.progress.coerceIn(0f, 1f)
                                val slideOffset = hiddenOffset * progress
                                val hideOffset =
                                  hiddenOffset * (1 - navBarHeightPx / NavigationBarHeight.toPx())
                                slideOffset + hideOffset
                              }
                          },
                    )
                  } else {
                    Box(
                      modifier =
                        Modifier.align(Alignment.BottomCenter)
                          .height(navSlideDistance)
                          .offset(y = navOffsetY)
                    ) {
                      FloatingNavigationToolbar(
                        items = navigationItems,
                        pureBlack = pureBlack,
                        onMusicFlowClick =
                          if (musicFlowEnabled) {
                            { navController.navigate("music_flow") { launchSingleTop = true } }
                          } else null,
                        musicFlowIconRes = R.drawable.swipe_vertical,
                        musicFlowContentDescription = stringResource(R.string.music_flow),
                        onShuffleClick = onShuffleClick,
                        shuffleEnabled = shuffleEnabled,
                        shuffleIconRes = R.drawable.shuffle,
                        shuffleContentDescription = stringResource(R.string.shuffle),
                        onAiHubClick = {
                          navController.navigate("settings/ai") { launchSingleTop = true }
                        },
                        aiHubIconRes = R.drawable.ai_pfp,
                        aiHubContentDescription = stringResource(R.string.ai_lyrics_translation),
                        onWrappedClick = {
                          navController.navigate("wrapped") { launchSingleTop = true }
                        },
                        onSearchLongClick = onRailSearchLongClick,
                        isSelected = { screen ->
                          currentRoute == screen.route ||
                            currentRoute?.startsWith("${screen.route}/") == true
                        },
                        onItemClick = onNavItemClick,
                        modifier =
                          Modifier.align(Alignment.BottomCenter)
                            .padding(
                              start = FloatingToolbarHorizontalPadding,
                              end = FloatingToolbarHorizontalPadding,
                              bottom = bottomInset + FloatingToolbarBottomPadding,
                            )
                            .height(NavigationBarHeight),
                      )
                    }

                    Box(
                      modifier =
                        Modifier.fillMaxWidth()
                          .align(Alignment.BottomCenter)
                          .height(bottomInsetDp)
                          .graphicsLayer {
                            val progress = playerBottomSheetState.progress
                            alpha =
                              if (
                                progress > 0f ||
                                  useFloatingNavBar ||
                                  !shouldShowNavigationBar ||
                                  (useNewMiniPlayerDesign && !shouldShowNavigationBar)
                              )
                                0f
                              else 1f
                          }
                          .background(baseBg)
                    )
                  }
                }
              } else {
                if (
                  currentRoute != "update" &&
                    currentRoute != "listen_together/chat" &&
                    currentRoute != "ambient_mode" &&
                    currentRoute != "music_flow" &&
                    currentRoute != "uptime" &&
                    currentRoute != "wrapped" &&
                    currentRoute?.startsWith("settings") != true
                ) {
                  BottomSheetPlayer(
                    state = playerBottomSheetState,
                    navController = navController,
                    pureBlack = pureBlack,
                    expandQueueRequested = expandQueueRequested,
                    onQueueExpanded = { expandQueueRequested = false },
                    showPlayerMenuRequested = showPlayerMenuRequested,
                    onPlayerMenuShown = { showPlayerMenuRequested = false },
                    showLyricsRequested = showLyricsRequested,
                    onLyricsShown = { showLyricsRequested = false },
                  )
                }

                Box(
                  modifier =
                    Modifier.fillMaxWidth()
                      .align(Alignment.BottomCenter)
                      .height(bottomInsetDp)
                      .graphicsLayer {
                        val progress = playerBottomSheetState.progress
                        alpha =
                          if (
                            progress > 0f ||
                              useFloatingNavBar ||
                              !shouldShowNavigationBar ||
                              (useNewMiniPlayerDesign && !shouldShowNavigationBar)
                          )
                            0f
                          else 1f
                      }
                      .background(baseBg)
                )
              }
            },
            modifier =
              Modifier.fillMaxSize()
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .then(
                  if (useFloatingNavBar) {
                    Modifier.nestedScroll(floatingNavBarScrollConnection)
                  } else {
                    Modifier
                  }
                ),
          ) {
            Row(Modifier.fillMaxSize()) {
              val onRailItemClick: (Screens, Boolean) -> Unit =
                remember(
                  navController,
                  coroutineScope,
                  topAppBarScrollBehavior,
                  playerBottomSheetState,
                ) {
                  { screen: Screens, isSelected: Boolean ->
                    if (playerBottomSheetState.isExpanded) {
                      playerBottomSheetState.collapseSoft()
                    }

                    if (isSelected) {
                      navController.currentBackStackEntry
                        ?.savedStateHandle
                        ?.set("scrollToTop", true)
                      coroutineScope.launch { topAppBarScrollBehavior.state.resetHeightOffset() }
                    } else {
                      navController.navigate(screen.route) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                      }
                    }
                  }
                }

              if (showRail && currentRoute != "update") {
                AppNavigationRail(
                  navigationItems = navigationItems,
                  currentRoute = currentRoute,
                  onItemClick = onRailItemClick,
                  pureBlack = pureBlack,
                  onSearchLongClick = onRailSearchLongClick,
                  onMusicFlowClick =
                    if (musicFlowEnabled) {
                      { navController.navigate("music_flow") { launchSingleTop = true } }
                    } else null,
                  musicFlowIconRes = R.drawable.swipe_vertical,
                  musicFlowContentDescription = stringResource(R.string.music_flow),
                  onShuffleClick = onShuffleClick,
                  shuffleEnabled = shuffleEnabled,
                  shuffleIconRes = R.drawable.shuffle,
                  shuffleContentDescription = stringResource(R.string.shuffle),
                  onAiHubClick = {
                    navController.navigate("settings/ai") { launchSingleTop = true }
                  },
                  aiHubIconRes = R.drawable.ai_pfp,
                  aiHubContentDescription = stringResource(R.string.ai_lyrics_translation),
                )
              }
              Box(Modifier.weight(1f)) {
                NavHost(
                  navController = navController,
                  startDestination = startScreen.route,
                  enterTransition = {
                    val currentRouteIndex = navigationItems.indexOfFirst {
                      it.route == targetState.destination.route
                    }
                    val previousRouteIndex = navigationItems.indexOfFirst {
                      it.route == initialState.destination.route
                    }

                    if (currentRouteIndex == -1 || currentRouteIndex > previousRouteIndex)
                      slideInHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        it / 10
                      } + fadeIn(tween(300, easing = FastOutSlowInEasing))
                    else
                      slideInHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        -it / 10
                      } + fadeIn(tween(300, easing = FastOutSlowInEasing))
                  },
                  exitTransition = {
                    val currentRouteIndex = navigationItems.indexOfFirst {
                      it.route == initialState.destination.route
                    }
                    val targetRouteIndex = navigationItems.indexOfFirst {
                      it.route == targetState.destination.route
                    }

                    if (targetRouteIndex == -1 || targetRouteIndex > currentRouteIndex)
                      slideOutHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        -it / 10
                      } + fadeOut(tween(300, easing = FastOutSlowInEasing))
                    else
                      slideOutHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        it / 10
                      } + fadeOut(tween(300, easing = FastOutSlowInEasing))
                  },
                  popEnterTransition = {
                    val currentRouteIndex = navigationItems.indexOfFirst {
                      it.route == targetState.destination.route
                    }
                    val previousRouteIndex = navigationItems.indexOfFirst {
                      it.route == initialState.destination.route
                    }

                    if (previousRouteIndex != -1 && previousRouteIndex < currentRouteIndex)
                      slideInHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        it / 10
                      } + fadeIn(tween(300, easing = FastOutSlowInEasing))
                    else
                      slideInHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        -it / 10
                      } + fadeIn(tween(300, easing = FastOutSlowInEasing))
                  },
                  popExitTransition = {
                    val currentRouteIndex = navigationItems.indexOfFirst {
                      it.route == initialState.destination.route
                    }
                    val targetRouteIndex = navigationItems.indexOfFirst {
                      it.route == targetState.destination.route
                    }

                    if (currentRouteIndex != -1 && currentRouteIndex < targetRouteIndex)
                      slideOutHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        -it / 10
                      } + fadeOut(tween(300, easing = FastOutSlowInEasing))
                    else
                      slideOutHorizontally(animationSpec = tween(300, easing = FastOutSlowInEasing)) {
                        it / 10
                      } + fadeOut(tween(300, easing = FastOutSlowInEasing))
                  },
                  modifier =
                    Modifier.layerBackdrop(appBackdrop)
                      .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection),
                ) {
                  navigationBuilder(
                    navController = navController,
                    scrollBehavior = topAppBarScrollBehavior,
                    activity = this@MainActivity,
                    snackbarHostState = snackbarHostState,
                  )
                }
              }
            }
          }

          BottomSheetMenu(
            state = LocalMenuState.current,
            modifier = Modifier.align(Alignment.BottomCenter),
          )

          BottomSheetPage(
            state = LocalBottomSheetPageState.current,
            modifier = Modifier.align(Alignment.BottomCenter),
          )

          if (showAudioDeviceBottomSheet) {
            AudioDeviceBottomSheet(onDismiss = { showAudioDeviceBottomSheet = false })
          }

          sharedSong?.let { song ->
            playerConnection?.let {
              Dialog(
                onDismissRequest = { sharedSong = null },
                properties = DialogProperties(usePlatformDefaultWidth = false),
              ) {
                Surface(
                  modifier = Modifier.padding(24.dp),
                  shape = RoundedCornerShape(16.dp),
                  color = AlertDialogDefaults.containerColor,
                  tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                  Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    YouTubeSongMenu(
                      song = song,
                      navController = navController,
                      onDismiss = { sharedSong = null },
                    )
                  }
                }
              }
            }
          }

          RingtoneTrimmerDialog(
            isVisible = ringtoneUiState.showTrimmer,
            songId = ringtoneUiState.targetSongId,
            songTitle = ringtoneUiState.targetSongTitle,
            duration = ringtoneUiState.targetSongDuration,
            onDismiss = { ringtoneViewModel.hideTrimmer() },
            onResolveStreamUrl = { ringtoneViewModel.getStreamUrl(this@MainActivity, it) },
            onConfirm = { start, end ->
              ringtoneViewModel.setAsRingtone(this@MainActivity, start, end)
            },
          )

          if (ringtoneUiState.showProgress) {
            RingtoneProgressDialog(
              isVisible = ringtoneUiState.showProgress,
              progress = ringtoneUiState.progress,
              statusMessage = ringtoneUiState.statusMessage,
              isComplete = ringtoneUiState.isComplete,
              isSuccess = ringtoneUiState.isSuccess,
              onDismiss = { ringtoneViewModel.dismissProgress() },
              onOpenSettings = { ringtoneViewModel.openRingtoneSettings(this@MainActivity) },
            )
          }

          if (showSettingDialoge) {
            SettingDialoge(
              onDismissRequest = { showSettingDialoge = false },
              onNavigate = { route ->
                showSettingDialoge = false
                navController.navigate(route)
              },
              homeViewModel = homeViewModel,
            )
          }

          var showPartyBomb by remember {
            val today = java.time.LocalDate.now()
            mutableStateOf(today.month == java.time.Month.OCTOBER && today.dayOfMonth == 14)
          }
          if (showPartyBomb) {
            val parties = remember {
              listOf(
                Party(
                  speed = 30f,
                  maxSpeed = 70f,
                  damping = 0.9f,
                  angle = 270,
                  spread = 60,
                  colors = listOf(0xfce18a, 0xff726d, 0xf4306d, 0xb48def),
                  emitter = Emitter(duration = 300, TimeUnit.MILLISECONDS).max(300),
                  position = Position.Relative(0.5, 1.0),
                ),
                Party(
                  speed = 30f,
                  maxSpeed = 70f,
                  damping = 0.9f,
                  angle = 315,
                  spread = 45,
                  colors = listOf(0xfce18a, 0xff726d, 0xf4306d, 0xb48def),
                  emitter = Emitter(duration = 300, TimeUnit.MILLISECONDS).max(300),
                  position = Position.Relative(0.0, 1.0),
                ),
                Party(
                  speed = 30f,
                  maxSpeed = 70f,
                  damping = 0.9f,
                  angle = 225,
                  spread = 45,
                  colors = listOf(0xfce18a, 0xff726d, 0xf4306d, 0xb48def),
                  emitter = Emitter(duration = 300, TimeUnit.MILLISECONDS).max(300),
                  position = Position.Relative(1.0, 1.0),
                ),
              )
            }
            KonfettiView(
              modifier = Modifier.fillMaxSize(),
              parties = parties,
              updateListener =
                object : OnParticleSystemUpdateListener {
                  override fun onParticleSystemEnded(
                    system: nl.dionsegijn.konfetti.core.PartySystem,
                    activeSystems: Int,
                  ) {
                    if (activeSystems == 0) showPartyBomb = false
                  }
                },
            )
          }
          }
            /* Snowfall overlay temporarily disabled (commented out to restore later).
            var uiReadyForSeasonal by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
              withFrameNanos { }
              uiReadyForSeasonal = true
            }
            AnimatedVisibility(
              visible = uiReadyForSeasonal && !newYearUiState.showCelebrationOverlay,
              enter = fadeIn(tween(durationMillis = 300)),
              exit = fadeOut(tween(durationMillis = 150)),
            ) {
              SnowfallOverlay(
                controller = snowfallController,
                modifier = Modifier.fillMaxSize(),
              )
            }
            */
            NewYearCelebrationOverlay(
              controller = newYearController,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }

  private fun handleDeepLinkIntent(intent: Intent, navController: NavHostController) {
    var uri = intent.data
    if (uri == null) {
      val extraText = intent.extras?.getString(Intent.EXTRA_TEXT)
      if (extraText != null) {
        val urlRegex = "(https?://[^\\s]+)".toRegex()
        val match = urlRegex.find(extraText)
        if (match != null) {
          uri = match.value.toUri()
        }
      }
    }
    if (uri == null) return

    intent.data = null
    intent.removeExtra(Intent.EXTRA_TEXT)
    val coroutineScope = lifecycle.coroutineScope

    val listenCode =
      uri.getQueryParameter("code")
        ?: uri.getQueryParameter("room")
        ?: uri.pathSegments.getOrNull(1)
    val isListenLink =
      uri.pathSegments.firstOrNull() == "listen" ||
        uri.host?.equals("listen", ignoreCase = true) == true
    if (!listenCode.isNullOrBlank() && isListenLink) {
      val username = dataStore.get(ListenTogetherUsernameKey, "").ifBlank { "Guest" }
      listenTogetherManager.joinRoom(listenCode, username)
      return
    }

    when (val path = uri.pathSegments.firstOrNull()) {
      "playlist" -> {
        val playlistId = validOnlinePlaylistId(uri.getQueryParameter("list"))
        if (playlistId == null) {
          android.widget.Toast.makeText(
              this,
              R.string.invalid_playlist_url,
              android.widget.Toast.LENGTH_SHORT,
            )
            .show()
        } else {
          if (playlistId.startsWith("OLAK5uy_")) {
            coroutineScope.launch(Dispatchers.IO) {
              YouTube.albumSongs(playlistId)
                .onSuccess { songs ->
                  songs.firstOrNull()?.album?.id?.let { browseId ->
                    withContext(Dispatchers.Main) {
                      navController.navigate("album/${URLEncoder.encode(browseId, "UTF-8")}")
                    }
                  }
                }
                .onFailure { reportException(it) }
            }
          } else {
            onlinePlaylistRoute(playlistId)?.let { navController.navigate(it) }
          }
        }
      }
      "browse" ->
        uri.lastPathSegment?.let { browseId ->
          navController.navigate("album/${URLEncoder.encode(browseId, "UTF-8")}")
        }
      "channel",
      "c" ->
        uri.lastPathSegment?.let { artistId ->
          navController.navigate("artist/${URLEncoder.encode(artistId, "UTF-8")}")
        }
      "search" -> {
        uri.getQueryParameter("q")?.let {
          navController.navigate("search/${URLEncoder.encode(it, "UTF-8")}")
        }
      }
      else -> {
        val videoId =
          when {
            path == "watch" -> uri.getQueryParameter("v")
            path == "shorts" -> uri.pathSegments.getOrNull(1)
            path == "v" || path == "embed" ->
              uri.pathSegments.getOrNull(1) ?: uri.pathSegments.firstOrNull()
            uri.host == "youtu.be" || uri.host == "share.echomusic.fun" ->
              uri.pathSegments.firstOrNull()
            else -> null
          }

        val playlistId = uri.getQueryParameter("list")

        if (videoId != null) {
          coroutineScope.launch(Dispatchers.IO) {
            YouTube.queue(listOf(videoId), playlistId)
              .onSuccess { queue ->
                withContext(Dispatchers.Main) {
                  var attempts = 0
                  while (playerConnection == null && attempts < 20) {
                    delay(100)
                    attempts++
                  }
                  playerConnection?.playQueue(
                    YouTubeQueue(
                      WatchEndpoint(videoId = queue.firstOrNull()?.id, playlistId = playlistId),
                      queue.firstOrNull()?.toMediaMetadata(),
                    )
                  )
                }
              }
              .onFailure { reportException(it) }
          }
        } else if (playlistId != null) {
          coroutineScope.launch(Dispatchers.IO) {
            YouTube.queue(null, playlistId)
              .onSuccess { queue ->
                val firstItem = queue.firstOrNull()
                withContext(Dispatchers.Main) {
                  var attempts = 0
                  while (playerConnection == null && attempts < 20) {
                    delay(100)
                    attempts++
                  }
                  playerConnection?.playQueue(
                    YouTubeQueue(
                      WatchEndpoint(videoId = firstItem?.id, playlistId = playlistId),
                      firstItem?.toMediaMetadata(),
                    )
                  )
                }
              }
              .onFailure { reportException(it) }
          }
        }
      }
    }
  }

  @SuppressLint("ObsoleteSdkInt")
  private fun setSystemBarAppearance(isDark: Boolean) {
    WindowCompat.getInsetsController(window, window.decorView.rootView).apply {
      isAppearanceLightStatusBars = !isDark
      isAppearanceLightNavigationBars = !isDark
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      window.statusBarColor =
        (if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.2f)).toArgb()
    }
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      window.navigationBarColor =
        (if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.2f)).toArgb()
    }
  }

  private fun handleAssistantSearchIntent(
    intent: Intent,
    navController: NavHostController,
  ) {
    if (intent.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
      // A recreated activity gets the same intent again: play it only once.
      if (intent.getBooleanExtra(EXTRA_VOICE_REQUEST_HANDLED, false)) return
      intent.putExtra(EXTRA_VOICE_REQUEST_HANDLED, true)
      val query = intent.getStringExtra(android.app.SearchManager.QUERY)
      val extras = intent.extras
      val request = ++voiceRequestCount
      lifecycleScope.launch {
        // On a cold start the voice request arrives before the service is connected.
        val connection = snapshotFlow { playerConnection }.filterNotNull().first()
        val queue =
          withContext(Dispatchers.IO) {
            runCatching {
                connection.service.mediaLibrarySessionCallback.voiceSearchQueue(query, extras)
              }
              .onFailure(::reportException)
              .getOrNull()
          }
        queue?.mediaItems?.getOrNull(queue.startIndex)?.let {
          connection.service.warmArtwork(it.mediaMetadata.artworkUri)
        }
        // A later request already took over.
        if (request != voiceRequestCount) return@launch
        when {
          queue != null ->
            connection.playQueue(
              ListQueue(
                items = queue.mediaItems,
                startIndex = queue.startIndex,
                position = queue.startPositionMs.coerceAtLeast(0L),
              )
            )
          // Nothing to play: at least show what was asked for.
          !query.isNullOrBlank() ->
            navController.navigate("search/${URLEncoder.encode(query, "UTF-8")}")
        }
      }
    }
  }
}

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalRingtoneViewModel =
  compositionLocalOf<RingtoneViewModel> { error("No RingtoneViewModel provided") }

val LocalPlayerConnection =
  staticCompositionLocalOf<PlayerConnection?> { error("No PlayerConnection provided") }

val LocalPlayerAwareWindowInsets =
  compositionLocalOf<WindowInsets> { error("No WindowInsets provided") }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }
val LocalSyncUtils = staticCompositionLocalOf<SyncUtils> { error("No SyncUtils provided") }
val LocalListenTogetherManager =
  staticCompositionLocalOf<neko.music.app.listentogether.ListenTogetherManager?> { null }
val LocalIsPlayerExpanded = compositionLocalOf { false }
val LocalExpandPlayer = staticCompositionLocalOf<() -> Unit> { {} }
