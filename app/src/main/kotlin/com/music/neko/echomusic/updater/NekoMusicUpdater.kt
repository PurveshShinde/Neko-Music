package neko.music.app.echomusic.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.security.MessageDigest
import androidx.navigation.NavHostController
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import coil3.compose.AsyncImage
import neko.music.app.BuildConfig
import neko.music.app.R
import neko.music.app.echomusic.updater.downloadmanager.DownloadNotificationManager
import neko.music.app.echomusic.updater.downloadmanager.UpdateDownloadWorker
import neko.music.app.ui.component.AnimatedActionButton
import neko.music.app.ui.component.ChangelogItem
import neko.music.app.ui.component.DefaultDialog
import neko.music.app.ui.component.ErrorSnackbar
import neko.music.app.ui.component.ExpressiveIconButton
import neko.music.app.ui.component.detachedItemShape
import neko.music.app.ui.component.endItemShape
import neko.music.app.ui.component.leadingItemShape
import neko.music.app.ui.component.middleItemShape
import neko.music.app.ui.component.parseMarkdown
import neko.music.app.ui.utils.parseMarkdownToSections
import neko.music.app.ui.utils.parseSimpleMarkdown
import java.io.File
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ChangelogSection(val title: String, val items: List<String>)

sealed class EchoUpdateStatus {
  object Idle : EchoUpdateStatus()

  object Checking : EchoUpdateStatus()

  data class Available(
    val version: String,
    val changelog: List<ChangelogSection>,
    val size: String,
    val releaseDate: String,
    val description: String?,
    val imageUrl: String?,
    val apkUrl: String?
  ) : EchoUpdateStatus()

  data class NoUpdate(val version: String) : EchoUpdateStatus()

  data class Error(val message: String) : EchoUpdateStatus()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateScreen(navController: NavHostController) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var status by remember {
    mutableStateOf<EchoUpdateStatus>(EchoUpdateStatus.NoUpdate(BuildConfig.VERSION_NAME))
  }
  var isDownloading by remember { mutableStateOf(false) }
  var downloadProgress by remember { mutableStateOf(0f) }
  var isDownloadComplete by remember { mutableStateOf(false) }
  var downloadedFile by remember { mutableStateOf<File?>(null) }
  val snackbarHostState = remember { SnackbarHostState() }

  val currentVersion = BuildConfig.VERSION_NAME
  val autoUpdateCheckEnabled = getAutoUpdateCheckSetting(context)

  LaunchedEffect(Unit) { DownloadNotificationManager.initialize(context) }

  LaunchedEffect(Unit) {
    WorkManager.getInstance(context)
      .getWorkInfosForUniqueWorkLiveData("update_download")
      .observeForever { workInfos ->
        val workInfo = workInfos?.firstOrNull() ?: return@observeForever

        when (workInfo.state) {
          WorkInfo.State.RUNNING -> {
            isDownloading = true
            downloadProgress = workInfo.progress.getFloat("progress", 0f)
          }
          WorkInfo.State.SUCCEEDED -> {
            isDownloading = false
            isDownloadComplete = true
            val filePath = workInfo.outputData.getString("file_path")
            if (filePath != null) {
              downloadedFile = File(filePath)
            }
          }
          WorkInfo.State.FAILED -> {
            isDownloading = false
            scope.launch {
              snackbarHostState.showSnackbar(context.getString(R.string.download_failed))
            }
          }
          WorkInfo.State.CANCELLED -> {
            isDownloading = false
            downloadProgress = 0f
          }
          else -> {}
        }
      }
  }

  LaunchedEffect(isDownloadComplete, downloadedFile) {
    if (isDownloadComplete && downloadedFile != null) {
      if (!downloadedFile!!.exists()) {
        isDownloadComplete = false
        downloadedFile = null
        downloadProgress = 0f
      }
    }
  }

  fun triggerUpdateCheck() {
    status = EchoUpdateStatus.Checking
    scope.launch {
      delay(1000L)
      checkForUpdate(
        context = context,
        onSuccess = { tag, isAvailable, changelog, size, date, description, imageUrl, apkUrl, _ ->
          saveLastCheckedTime(
            context,
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy, h:mm a"))
          )
          saveUpdateAvailableState(context, isAvailable)
          status =
            if (isAvailable) {
              EchoUpdateStatus.Available(
                version = tag,
                changelog = changelog,
                size = size,
                releaseDate = date,
                description = description,
                imageUrl = imageUrl,
                apkUrl = apkUrl
              )
            } else {
              EchoUpdateStatus.NoUpdate(tag)
            }
        },
        onError = {
          status = EchoUpdateStatus.Error(context.getString(R.string.cant_check_updates))
        }
      )
    }
  }

  LaunchedEffect(Unit) {
    if (autoUpdateCheckEnabled) {
      triggerUpdateCheck()
    }
  }

  val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

  Scaffold(
    topBar = {
      LargeTopAppBar(
        title = {
          val titleText =
            if (status is EchoUpdateStatus.Available) {
              buildAnnotatedString {
                append(stringResource(R.string.new_update) + " ")
                withStyle(
                  SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                ) {
                  append((status as EchoUpdateStatus.Available).version)
                }
              }
            } else {
              AnnotatedString(stringResource(R.string.settings_check_updates_title))
            }
          Text(text = titleText, maxLines = 1)
        },
        navigationIcon = {
          Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp)) {
            ExpressiveIconButton(
              onClick = { navController.navigateUp() },
              painter = painterResource(R.drawable.arrow_back),
              contentDescription = stringResource(R.string.cancel),
              containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
              contentColor = MaterialTheme.colorScheme.onSurface
            )
          }
        },
        scrollBehavior = scrollBehavior,
        colors =
          TopAppBarDefaults.largeTopAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground
          )
      )
    },
    bottomBar = {
      Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .padding(WindowInsets.navigationBars.asPaddingValues())
              .padding(horizontal = 24.dp, vertical = 16.dp),
          horizontalAlignment = Alignment.CenterHorizontally
        ) {
          when (val currentStatus = status) {
            is EchoUpdateStatus.Idle,
            is EchoUpdateStatus.Checking,
            is EchoUpdateStatus.NoUpdate,
            is EchoUpdateStatus.Error -> {
              AnimatedActionButton(
                text = stringResource(R.string.check_for_update),
                onClick = { triggerUpdateCheck() },
                enabled = currentStatus !is EchoUpdateStatus.Checking && !isDownloading,
                modifier = Modifier.fillMaxWidth()
              )
            }
            is EchoUpdateStatus.Available -> {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
              ) {
                AnimatedActionButton(
                  text = stringResource(R.string.later),
                  onClick = { navController.navigateUp() },
                  modifier = Modifier.weight(1f),
                  isOutlined = true,
                  enabled = !isDownloading
                )
                AnimatedActionButton(
                  text =
                    if (isDownloading) "${(downloadProgress * 100).toInt()}%"
                    else if (isDownloadComplete) stringResource(R.string.install)
                    else stringResource(R.string.update_available),
                  onClick = {
                    if (isDownloadComplete) {
                      val file = downloadedFile
                      if (file == null || !file.exists()) {
                        isDownloadComplete = false
                        downloadedFile = null
                        downloadProgress = 0f
                        return@AnimatedActionButton
                      }
                      file.let { f ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                          if (!context.packageManager.canRequestPackageInstalls()) {
                            val intent =
                              Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                                .apply { data = Uri.parse("package:${context.packageName}") }
                            context.startActivity(intent)
                            return@let
                          }
                        }
                        val uri =
                          FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.FileProvider",
                            file
                          )
                        val installIntent =
                          Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                          }
                        ContextCompat.startActivity(context, installIntent, null)
                      }
                    } else {
                      val urlToDownload =
                        currentStatus.apkUrl
                          ?: neko.music.app.config.NekoUpdateConfig.releaseApkUrl(currentStatus.version)

                      val constraints =
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

                      val downloadRequest =
                        OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
                          .setInputData(
                            workDataOf(
                              "apk_url" to urlToDownload,
                              "version" to currentStatus.version,
                              "file_size" to currentStatus.size
                            )
                          )
                          .setConstraints(constraints)
                          .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            10,
                            java.util.concurrent.TimeUnit.SECONDS
                          )
                          .addTag("update_download")
                          .build()
                      WorkManager.getInstance(context)
                        .enqueueUniqueWork(
                          "update_download",
                          ExistingWorkPolicy.REPLACE,
                          downloadRequest
                        )
                      isDownloading = true
                    }
                  },
                  modifier = Modifier.weight(1f),
                  enabled = !isDownloading || isDownloadComplete
                )
              }
            }
          }
        }
      }
    },
    snackbarHost = { ErrorSnackbar(hostState = snackbarHostState) },
    containerColor = MaterialTheme.colorScheme.background,
    modifier =
      Modifier.widthIn(max = 700.dp)
        .fillMaxSize()
        .nestedScroll(scrollBehavior.nestedScrollConnection)
  ) { padding ->
    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        item {
          val contentModifier =
            if (status is EchoUpdateStatus.Available) {
              Modifier.fillMaxWidth()
            } else {
              Modifier.fillParentMaxSize()
            }

          Box(modifier = contentModifier, contentAlignment = Alignment.Center) {
            when (val currentStatus = status) {
              is EchoUpdateStatus.Checking -> {
                androidx.compose.material3.ContainedLoadingIndicator(
                  modifier = Modifier.size(64.dp)
                )
              }
              is EchoUpdateStatus.NoUpdate -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Icon(
                    painter = painterResource(R.drawable.deployed_app_update),
                    contentDescription = null,
                    modifier = Modifier.size(120.dp),
                    tint = MaterialTheme.colorScheme.primary
                  )
                  Spacer(modifier = Modifier.height(24.dp))
                  Text(
                    text = stringResource(R.string.on_latest_version),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                  )
                  Spacer(modifier = Modifier.height(8.dp))
                  Text(
                    text = stringResource(R.string.current_version_v, currentStatus.version),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                  )
                }
              }
              is EchoUpdateStatus.Error -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                  Icon(
                    painter = painterResource(R.drawable.error),
                    contentDescription = null,
                    modifier = Modifier.size(120.dp),
                    tint = MaterialTheme.colorScheme.error
                  )
                  Spacer(modifier = Modifier.height(24.dp))
                  Text(
                    text = currentStatus.message,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                  )
                }
              }
              is EchoUpdateStatus.Available -> {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                  Spacer(modifier = Modifier.height(12.dp))
                  Text(
                    text = stringResource(R.string.release_date_v, currentStatus.releaseDate),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  Text(
                    text = stringResource(R.string.update_size_v, currentStatus.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  Spacer(modifier = Modifier.height(24.dp))
                  if (!currentStatus.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                      model = currentStatus.imageUrl,
                      contentDescription = null,
                      modifier =
                        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(24.dp)),
                      contentScale = ContentScale.Crop
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                  }
                  if (!currentStatus.description.isNullOrBlank()) {
                    val annotatedText = currentStatus.description.parseMarkdown()

                    ClickableText(
                      text = annotatedText,
                      onClick = { offset ->
                        annotatedText
                          .getStringAnnotations("URL", offset, offset)
                          .firstOrNull()
                          ?.let {
                            ContextCompat.startActivity(
                              context,
                              Intent(Intent.ACTION_VIEW, Uri.parse(it.item)),
                              null
                            )
                          }
                      },
                      style =
                        MaterialTheme.typography.bodyMedium.copy(
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                          lineHeight = 20.sp
                        ),
                      modifier = Modifier.padding(bottom = 24.dp)
                    )
                  }

                  currentStatus.changelog.forEach { section ->
                    Text(
                      text = section.title,
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onBackground,
                      modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                    )
                    section.items.forEachIndexed { index, item ->
                      val shape =
                        when {
                          section.items.size == 1 -> detachedItemShape()
                          index == 0 -> leadingItemShape()
                          index == section.items.size - 1 -> endItemShape()
                          else -> middleItemShape()
                        }
                      ChangelogItem(text = item, shape = shape)
                      if (index != section.items.size - 1) {
                        Spacer(modifier = Modifier.height(2.dp))
                      }
                    }
                  }

                  if (currentStatus.changelog.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(24.dp))
                  }

                  if (isDownloading) {
                    if (downloadProgress > 0f) {
                      androidx.compose.material3.LinearProgressIndicator(
                        progress = downloadProgress,
                        modifier =
                          Modifier.fillMaxWidth()
                            .height(8.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                      )
                    } else {
                      androidx.compose.material3.LinearProgressIndicator(
                        modifier =
                          Modifier.fillMaxWidth()
                            .height(8.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                      )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                  }
                }
              }
              else -> {}
            }
          }
        }
      }
    }
  }
}

const val PREFS_NAME = "settings"
const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
const val KEY_LAST_CHECKED_TIME = "last_checked_time"
const val KEY_BETA_UPDATES = "beta_updates"
const val KEY_UPDATE_AVAILABLE = "update_available"

fun getUpdateAvailableState(context: Context): Boolean {
  if (!neko.music.app.config.NekoUpdateConfig.isConfigured) return false
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getBoolean(KEY_UPDATE_AVAILABLE, false)
}

fun saveUpdateAvailableState(context: Context, available: Boolean) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  val actualAvailable = available && neko.music.app.config.NekoUpdateConfig.isConfigured
  sharedPrefs.edit().putBoolean(KEY_UPDATE_AVAILABLE, actualAvailable).apply()
}

fun getAutoUpdateCheckSetting(context: Context): Boolean {
  if (!neko.music.app.config.NekoUpdateConfig.isConfigured) return false
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getBoolean(KEY_AUTO_UPDATE_CHECK, true)
}

fun saveAutoUpdateCheckSetting(context: Context, enabled: Boolean) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putBoolean(KEY_AUTO_UPDATE_CHECK, enabled).apply()
}

const val KEY_UPDATE_NOTIFICATIONS = "update_notifications"

fun getUpdateNotificationsSetting(context: Context): Boolean {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getBoolean(KEY_UPDATE_NOTIFICATIONS, true)
}

fun saveUpdateNotificationsSetting(context: Context, enabled: Boolean) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putBoolean(KEY_UPDATE_NOTIFICATIONS, enabled).apply()
}

fun saveLastCheckedTime(context: Context, timestamp: String) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putString(KEY_LAST_CHECKED_TIME, timestamp).apply()
}

fun getLastCheckedTime(context: Context): String {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getString(KEY_LAST_CHECKED_TIME, "") ?: ""
}

fun getBetaUpdatesSetting(context: Context): Boolean {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getBoolean(KEY_BETA_UPDATES, false)
}

fun saveBetaUpdatesSetting(context: Context, enabled: Boolean) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putBoolean(KEY_BETA_UPDATES, enabled).apply()
}

private fun formatGitHubDate(githubDate: String): String =
  try {
    val githubFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
    val displayFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy, h:mm a")
    val dateTime = LocalDateTime.parse(githubDate, githubFormatter)
    dateTime.format(displayFormatter)
  } catch (e: Exception) {
    githubDate
  }

fun isNewerVersion(latestVersion: String, currentVersion: String): Boolean {
  val latestVersionClean = latestVersion.removePrefix("b").removePrefix("v")
  val currentVersionClean = currentVersion.removePrefix("b").removePrefix("v")

  val latestParts = latestVersionClean.split(".").map { it.toIntOrNull() ?: 0 }
  val currentParts = currentVersionClean.split(".").map { it.toIntOrNull() ?: 0 }

  for (i in 0 until maxOf(latestParts.size, currentParts.size)) {
    val latest = latestParts.getOrElse(i) { 0 }
    val current = currentParts.getOrElse(i) { 0 }
    when {
      latest > current -> return true
      latest < current -> return false
    }
  }

  if (latestVersionClean == currentVersionClean) {
    val latestIsBeta = latestVersion.startsWith("b")
    val currentIsBeta = currentVersion.startsWith("b")

    if (currentIsBeta && !latestIsBeta) return true
  }

  return false
}

data class ReleaseApkCandidate(
  val name: String,
  val downloadUrl: String,
  val sizeInMB: String,
  val priority: Int,
)

fun selectBestApkAsset(assets: JSONArray): ReleaseApkCandidate? {
  val abis = Build.SUPPORTED_ABIS.map { it.lowercase() }
  val isArm64 = abis.any { it.contains("arm64") || it.contains("aarch64") }
  val isArmV7 = abis.any { it.contains("armeabi-v7a") || it.contains("armeabi") }
  val isX86_64 = abis.any { it.contains("x86_64") }
  val isX86 = abis.any { it == "x86" || (it.contains("x86") && !it.contains("x86_64")) }

  val candidates = mutableListOf<ReleaseApkCandidate>()

  for (i in 0 until assets.length()) {
    val asset = assets.getJSONObject(i)
    val name = asset.getString("name")
    val lowerName = name.lowercase()
    if (!lowerName.endsWith(".apk") || lowerName.contains("debug")) {
      continue
    }

    val mentionsArm64 =
      lowerName.contains("arm64") || lowerName.contains("v8a") || lowerName.contains("aarch64")
    val mentionsArmV7 =
      (lowerName.contains("v7a") || lowerName.contains("armeabi") || lowerName.contains("arm-")) &&
        !mentionsArm64
    val mentionsX86_64 =
      lowerName.contains("x86_64") || lowerName.contains("x86-64") || lowerName.contains("x64")
    val mentionsX86 = lowerName.contains("x86") && !mentionsX86_64
    val isUniversal =
      lowerName.contains("universal") || lowerName.contains("all-arch") || lowerName.contains("fat")

    // Explicitly reject foreign architecture APKs that are incompatible with this device
    if (mentionsArm64 && !isArm64) continue
    if (mentionsArmV7 && !isArmV7) continue
    if (mentionsX86_64 && !isX86_64) continue
    if (mentionsX86 && !isX86) continue

    // Do not assume an unlabeled APK is Universal. It must be explicitly Universal or have a compatible arch
    val hasKnownArch = mentionsArm64 || mentionsArmV7 || mentionsX86_64 || mentionsX86
    if (!hasKnownArch && !isUniversal) {
      continue
    }

    val sizeInBytes = asset.optLong("size", 0L)
    val sizeInMB =
      if (sizeInBytes > 0) {
        String.format(java.util.Locale.US, "%.1f MB", sizeInBytes / (1024.0 * 1024.0))
      } else {
        ""
      }
    val downloadUrl = asset.getString("browser_download_url")

    // Priority ranking:
    // 1: Primary native ABI match for device
    // 2: Universal fallback
    // 3: Secondary compatible ABI (e.g. 32-bit armv7 on 64-bit device if supported)
    val priority =
      when {
        isArm64 && mentionsArm64 -> 1
        isX86_64 && mentionsX86_64 -> 1
        !isArm64 && isArmV7 && mentionsArmV7 -> 1
        !isX86_64 && isX86 && mentionsX86 -> 1
        isUniversal -> 2
        isArm64 && isArmV7 && mentionsArmV7 -> 3
        isX86_64 && isX86 && mentionsX86 -> 3
        else -> continue
      }
    candidates.add(ReleaseApkCandidate(name, downloadUrl, sizeInMB, priority))
  }

  return candidates.minByOrNull { it.priority }
}

private fun getSha256Digest(bytes: ByteArray): String {
  val md = MessageDigest.getInstance("SHA-256")
  return md.digest(bytes).joinToString("") { "%02x".format(it) }
}

/**
 * Cryptographically verifies that the downloaded APK's signing certificate matches
 * the trusted signing certificate of the currently installed Neko Music application.
 *
 * Supports API 28+ (GET_SIGNING_CERTIFICATES, multiple signers, and key rotation history)
 * and API 26-27 (GET_SIGNATURES).
 */
fun isApkSignatureMatching(context: Context, apkFile: File): Boolean {
  return try {
    val pm = context.packageManager
    val signingFlags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
      } else {
        @Suppress("DEPRECATION")
        PackageManager.GET_SIGNATURES
      }

    val installedPkg =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(
          context.packageName,
          PackageManager.PackageInfoFlags.of(signingFlags.toLong()),
        )
      } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, signingFlags)
      }

    val archivePkg =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageArchiveInfo(
          apkFile.absolutePath,
          PackageManager.PackageInfoFlags.of(signingFlags.toLong()),
        )
      } else {
        @Suppress("DEPRECATION")
        pm.getPackageArchiveInfo(apkFile.absolutePath, signingFlags)
      } ?: return false

    // Preserve existing package name verification
    if (archivePkg.packageName != context.packageName) {
      Log.w(
        "ApkVerification",
        "Package name mismatch: expected ${context.packageName}, found ${archivePkg.packageName}",
      )
      return false
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val installedSigningInfo = installedPkg.signingInfo ?: return false
      val archiveSigningInfo = archivePkg.signingInfo ?: return false

      if (installedSigningInfo.hasMultipleSigners() || archiveSigningInfo.hasMultipleSigners()) {
        if (!installedSigningInfo.hasMultipleSigners() || !archiveSigningInfo.hasMultipleSigners()) {
          return false
        }
        val installedSigners =
          installedSigningInfo.apkContentsSigners
            ?.map { getSha256Digest(it.toByteArray()) }
            ?.toSet() ?: return false
        val archiveSigners =
          archiveSigningInfo.apkContentsSigners
            ?.map { getSha256Digest(it.toByteArray()) }
            ?.toSet() ?: return false
        return installedSigners.isNotEmpty() && installedSigners == archiveSigners
      }

      val installedCurrent =
        installedSigningInfo.apkContentsSigners
          ?.map { getSha256Digest(it.toByteArray()) }
          ?.toSet() ?: return false
      val archiveCurrent =
        archiveSigningInfo.apkContentsSigners
          ?.map { getSha256Digest(it.toByteArray()) }
          ?.toSet() ?: return false

      if (installedCurrent.isEmpty() || archiveCurrent.isEmpty()) {
        return false
      }

      if (installedCurrent == archiveCurrent) {
        return true
      }

      // Check key rotation lineage: the downloaded archive's signing history must contain the installed app's current signer
      val archiveHistory =
        archiveSigningInfo.signingCertificateHistory
          ?.map { getSha256Digest(it.toByteArray()) }
          ?.toSet() ?: emptySet()
      if (archiveHistory.isNotEmpty() && installedCurrent.all { it in archiveHistory }) {
        return true
      }

      Log.w("ApkVerification", "Certificate signature mismatch between installed app and downloaded APK.")
      return false
    } else {
      @Suppress("DEPRECATION")
      val installedSignatures =
        installedPkg.signatures?.map { getSha256Digest(it.toByteArray()) }?.toSet() ?: return false
      @Suppress("DEPRECATION")
      val archiveSignatures =
        archivePkg.signatures?.map { getSha256Digest(it.toByteArray()) }?.toSet() ?: return false

      val matches = installedSignatures.isNotEmpty() && installedSignatures == archiveSignatures
      if (!matches) {
        Log.w("ApkVerification", "Legacy certificate signature mismatch.")
      }
      return matches
    }
  } catch (e: Exception) {
    Log.e("ApkVerification", "Error verifying APK signatures: ${e.message}", e)
    false
  }
}

fun isApkValid(context: Context, file: File): Boolean {
  if (!file.exists() || file.length() < 1024L) return false
  return isApkSignatureMatching(context, file)
}

fun installDownloadedApk(context: Context, apkFile: File): Boolean {
  if (!isApkValid(context, apkFile)) {
    return false
  }

  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    if (!context.packageManager.canRequestPackageInstalls()) {
      val intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
          data = Uri.parse("package:${context.packageName}")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(intent)
      return false
    }
  }

  val uri =
    FileProvider.getUriForFile(
      context,
      "${context.packageName}.FileProvider",
      apkFile,
    )
  val installIntent =
    Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  context.startActivity(installIntent)
  return true
}

suspend fun checkForUpdate(
  context: Context,
  onSuccess:
    (
      tag: String,
      isAvailable: Boolean,
      changelog: List<ChangelogSection>,
      size: String,
      date: String,
      description: String?,
      imageUrl: String?,
      apkUrl: String?,
      downloadAssets: List<ReleaseDownloadAsset>,
    ) -> Unit,
  onError: () -> Unit,
) {
  withContext(Dispatchers.IO) {
    if (!neko.music.app.config.NekoUpdateConfig.isConfigured) {
      onSuccess("", false, emptyList(), "", "", null, null, null, emptyList())
      return@withContext
    }
    try {
      val url = URL(neko.music.app.config.NekoUpdateConfig.LATEST_RELEASE_API_URL)
      val json = url.openStream().bufferedReader().use { it.readText() }
      val targetRelease = JSONObject(json)

      // Ignore drafts
      if (targetRelease.optBoolean("draft", false)) {
        withContext(Dispatchers.Main) {
          onSuccess(BuildConfig.VERSION_NAME, false, emptyList(), "", "", null, null, null, emptyList())
        }
        return@withContext
      }

      // Ignore prereleases unless beta updates are enabled
      val isPrerelease = targetRelease.optBoolean("prerelease", false)
      if (isPrerelease && !getBetaUpdatesSetting(context)) {
        withContext(Dispatchers.Main) {
          onSuccess(BuildConfig.VERSION_NAME, false, emptyList(), "", "", null, null, null, emptyList())
        }
        return@withContext
      }

      val currentVersion = BuildConfig.VERSION_NAME
      val targetTagName = targetRelease.getString("tag_name")
      val shouldShow =
        neko.music.app.config.NekoUpdateConfig.isNewerVersion(currentVersion, targetTagName)

      if (shouldShow) {
        val tagWithPrefix = targetRelease.getString("tag_name")
        val displayTag = tagWithPrefix

        val changelogList = mutableListOf<ChangelogSection>()
        var description: String? = null
        var imageUrl: String? = null
        try {
          val changelogUrl =
            URL(neko.music.app.config.NekoUpdateConfig.changelogUrl(tagWithPrefix))
          val changelogJson = changelogUrl.openStream().bufferedReader().use { it.readText() }
          val changelogData = JSONObject(changelogJson)

          description = changelogData.optString("description").takeIf { it.isNotEmpty() }
          imageUrl = changelogData.optString("image").takeIf { it.isNotEmpty() }

          val changelogArray = changelogData.getJSONArray("changelog")
          for (j in 0 until changelogArray.length()) {
            val sectionObj = changelogArray.getJSONObject(j)
            val title = sectionObj.getString("title")
            val itemsArray = sectionObj.getJSONArray("items")
            val itemsList = mutableListOf<String>()
            for (k in 0 until itemsArray.length()) {
              itemsList.add(itemsArray.getString(k))
            }
            changelogList.add(ChangelogSection(title, itemsList))
          }
        } catch (e: Exception) {
          var body = targetRelease.optString("body", "")

          val imageRegex = Regex("!\\[(.*?)\\]\\((.*?)\\)")
          val match = imageRegex.find(body)
          if (match != null) {
            imageUrl = match.groupValues[2]
            body = body.replace(match.value, "").trim()
          }
          if (isGenericReleaseBody(body)) {
            val (repoDesc, repoSections) = fetchChangelogFromRepoMarkdown(tagWithPrefix)
            description = repoDesc
            changelogList.addAll(repoSections)
          } else {
            val (parsedDesc, parsedSections) = parseMarkdownToSections(body)
            description = parsedDesc ?: body.takeIf { parsedSections.isEmpty() }
            changelogList.addAll(parsedSections)
          }
        }

        val publishedAt = targetRelease.getString("published_at")
        val formattedReleaseDate = formatGitHubDate(publishedAt)
        val assets = targetRelease.optJSONArray("assets") ?: JSONArray()

        val selectedApk = selectBestApkAsset(assets)
        val downloadAssets = parseReleaseDownloadAssets(assets)
        val apkSizeInMB = selectedApk?.sizeInMB ?: ""
        val apkDownloadUrl = selectedApk?.downloadUrl ?: ""

        if (apkDownloadUrl.isNotEmpty()) {
          withContext(Dispatchers.Main) {
            onSuccess(
              displayTag,
              true,
              changelogList,
              apkSizeInMB,
              formattedReleaseDate,
              description,
              imageUrl,
              apkDownloadUrl,
              downloadAssets,
            )
          }
          return@withContext
        }
      }

      withContext(Dispatchers.Main) {
        onSuccess(currentVersion, false, emptyList(), "", "", null, null, null, emptyList())
      }
    } catch (e: Exception) {
      Log.e("UpdateCheck", "Error checking for updates: ${e.message}", e)
      withContext(Dispatchers.Main) { onError() }
    }
  }
}

const val KEY_LAST_SEEN_CHANGELOG_VERSION = "last_seen_changelog_version"
const val KEY_DISMISSED_UPDATE_VERSION = "dismissed_update_version"

fun getLastSeenChangelogVersion(context: Context): String {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getString(KEY_LAST_SEEN_CHANGELOG_VERSION, "") ?: ""
}

fun saveLastSeenChangelogVersion(context: Context, version: String) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putString(KEY_LAST_SEEN_CHANGELOG_VERSION, version).apply()
}

fun getDismissedUpdateVersion(context: Context): String {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  return sharedPrefs.getString(KEY_DISMISSED_UPDATE_VERSION, "") ?: ""
}

fun saveDismissedUpdateVersion(context: Context, version: String) {
  val sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  sharedPrefs.edit().putString(KEY_DISMISSED_UPDATE_VERSION, version).apply()
}

/**
 * Provides structured fallback release notes from local metadata when network access
 * is unavailable or GitHub API is unreachable on first launch after an update.
 */
fun getLocalChangelogFallback(currentVersion: String): WhatsNewInfo? {
  val cleanCurrent = currentVersion.removePrefix("b").removePrefix("v").trim()
  return when (cleanCurrent) {
    "0.0.2" -> WhatsNewInfo(
      changelog = listOf(
        ChangelogSection(
          title = "Added",
          items = listOf(
            "Vivi Music Spotify Integration: Lightweight GraphQL and web-session-based Spotify integration.",
            "WebView Session Authentication: In-app secure web login capturing session credentials (sp_dc, sp_key) with automated token refresh.",
            "Spotify Canvas Support: Canvas video artwork provider decoding background visual clips via Spotify's protobuf service.",
            "Dual Attribution & Legal Compliance: Preserved verbatim notices and standardized GPL-3.0 headers across all Spotify integration files."
          )
        ),
        ChangelogSection(
          title = "Changed",
          items = listOf(
            "Spotify Architecture Overhaul: Replaced legacy Spotube client dependencies with modern Ktor-based endpoints.",
            "Dynamic Client User-Agent Alignment: Replaced static version strings with dynamic BuildConfig.VERSION_NAME."
          )
        )
      ),
      description = "Welcome to Neko Music v0.0.2! Here is what's new in this release."
    )
    "0.0.1" -> WhatsNewInfo(
      changelog = listOf(
        ChangelogSection(
          title = "Added",
          items = listOf(
            "Neko Brand Identity: Launch icons, themed placeholder art, and updated visual assets.",
            "Redesigned About Screen: Developer links, project repository, and easter egg.",
            "Centralized Update Configuration: Fully decoupled update infrastructure routing to GitHub Releases."
          )
        )
      ),
      description = "Welcome to Neko Music v0.0.1!"
    )
    else -> null
  }
}

data class ReleaseDownloadAsset(
  val name: String,
  val downloadUrl: String,
  val sizeBytes: Long,
)

data class WhatsNewInfo(
  val changelog: List<ChangelogSection>,
  val description: String?,
  val downloadAssets: List<ReleaseDownloadAsset> = emptyList(),
  val releaseUrl: String = "",
)

/**
 * URLConnection defaults both connect and read timeouts to 0 (infinite) — opening a stream without
 * setting them can hang this Dispatchers.IO call indefinitely on a stalled request.
 */
private fun openTimedStream(url: String): java.io.InputStream =
  (URL(url).openConnection() as java.net.URLConnection)
    .apply {
      connectTimeout = 15_000
      readTimeout = 15_000
    }
    .getInputStream()

/**
 * Looks up the release whose tag matches [currentVersion] (not necessarily the latest — the user
 * may be a version or two behind "latest" right after installing an update) and returns its
 * changelog, mirroring the parsing [checkForUpdate] does for the newest release.
 */
suspend fun fetchChangelogForVersion(currentVersion: String): WhatsNewInfo? =
  withContext(Dispatchers.IO) {
    if (!neko.music.app.config.NekoUpdateConfig.isConfigured) {
      return@withContext null
    }
    try {
      val cleanCurrent = currentVersion.removePrefix("b").removePrefix("v").trim()
      val releasesJson =
        openTimedStream(neko.music.app.config.NekoUpdateConfig.ALL_RELEASES_API_URL)
          .bufferedReader()
          .use { it.readText() }
      val releases = JSONArray(releasesJson)

      var matchedRelease: JSONObject? = null
      for (i in 0 until releases.length()) {
        val release = releases.getJSONObject(i)
        val tagClean = release.getString("tag_name").removePrefix("b").removePrefix("v").trim()
        if (tagClean == cleanCurrent) {
          matchedRelease = release
          break
        }
      }
      val release = matchedRelease
      if (release == null) {
        val (repoDesc, repoSections) = fetchChangelogFromRepoMarkdown("v$cleanCurrent")
        if (repoDesc == null && repoSections.isEmpty()) return@withContext null
        return@withContext WhatsNewInfo(
          changelog = repoSections,
          description = repoDesc,
          releaseUrl = neko.music.app.config.NekoUpdateConfig.releasePageUrl("v$cleanCurrent"),
        )
      }
      val tag = release.getString("tag_name")
      val releaseUrl =
        release.optString("html_url").takeIf { it.isNotBlank() }
          ?: neko.music.app.config.NekoUpdateConfig.releasePageUrl(tag)
      val downloadAssets = parseReleaseDownloadAssets(release.optJSONArray("assets"))

      val changelogList = mutableListOf<ChangelogSection>()
      var description: String? = null
      try {
        val changelogJson =
          openTimedStream(
              neko.music.app.config.NekoUpdateConfig.changelogUrl(tag)
            )
            .bufferedReader()
            .use { it.readText() }
        val changelogData = JSONObject(changelogJson)
        description = changelogData.optString("description").takeIf { it.isNotEmpty() }
        val changelogArray = changelogData.getJSONArray("changelog")
        for (j in 0 until changelogArray.length()) {
          val sectionObj = changelogArray.getJSONObject(j)
          val title = sectionObj.getString("title")
          val itemsArray = sectionObj.getJSONArray("items")
          val itemsList = mutableListOf<String>()
          for (k in 0 until itemsArray.length()) {
            itemsList.add(itemsArray.getString(k))
          }
          changelogList.add(ChangelogSection(title, itemsList))
        }
      } catch (e: Exception) {
        var body = release.optString("body", "")
        val imageRegex = Regex("!\\[(.*?)\\]\\((.*?)\\)")
        imageRegex.find(body)?.let { match -> body = body.replace(match.value, "").trim() }
        if (isGenericReleaseBody(body)) {
          val (repoDesc, repoSections) = fetchChangelogFromRepoMarkdown(tag)
          description = repoDesc
          changelogList.addAll(repoSections)
        } else {
          val (parsedDesc, parsedSections) = parseMarkdownToSections(body)
          description = parsedDesc ?: body.takeIf { parsedSections.isEmpty() }
          changelogList.addAll(parsedSections)
        }
      }

      if (changelogList.isEmpty() && description.isNullOrBlank()) return@withContext null
      WhatsNewInfo(changelogList, description, downloadAssets, releaseUrl)
    } catch (e: Exception) {
      Log.e("WhatsNew", "Failed to fetch changelog for version $currentVersion: ${e.message}", e)
      null
    }
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewDialog(
  version: String,
  info: WhatsNewInfo,
  onDismiss: () -> Unit,
) {
  val categorized =
    remember(version, info) {
      val (effectiveDescription, effectiveSections) =
        if (info.changelog.isNotEmpty()) {
          Pair(info.description?.takeIf { it.isNotBlank() }, info.changelog)
        } else if (!info.description.isNullOrBlank()) {
          parseMarkdownToSections(info.description)
        } else {
          Pair(null, emptyList())
        }
      buildCategorizedReleaseNotes(
        version = version,
        description = effectiveDescription,
        sections = effectiveSections,
        releaseUrl = info.releaseUrl,
      )
    }
  val postSections = remember(categorized) { categorized.toPostUpdateSections() }
  val displayVersion =
    remember(version) {
      val clean = version.trim()
      if (clean.startsWith("v", ignoreCase = true)) clean else "v$clean"
    }

  androidx.compose.material3.BasicAlertDialog(
    onDismissRequest = onDismiss,
    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(max = 680.dp),
      shape = racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape(28.dp, 60),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 8.dp,
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "What's new in $displayVersion",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
        )

        LazyColumn(
          modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          categorized.introduction?.let { intro ->
            item(key = "whats_new_intro") {
              Text(
                text = parseSimpleMarkdown(intro, MaterialTheme.colorScheme.primary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
              )
            }
          }

          postSections.forEach { section ->
            item(key = "whats_new_header_${section.title}") {
              Text(
                text = section.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
              )
            }
            itemsIndexed(
              items = section.items,
              key = { idx, _ -> "whats_new_${section.title}_$idx" },
            ) { index, changelogItem ->
              val shape =
                when {
                  section.items.size == 1 -> detachedItemShape()
                  index == 0 -> leadingItemShape()
                  index == section.items.size - 1 -> endItemShape()
                  else -> middleItemShape()
                }
              ChangelogItem(text = changelogItem, shape = shape)
            }
          }

          if (categorized.contributors.isNotEmpty()) {
            item(key = "whats_new_contributors_header") {
              Text(
                text = "Contributors",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
              )
            }
            item(key = "whats_new_contributors_list") {
              ContributorsSection(contributors = categorized.contributors)
            }
          }

          item(key = "whats_new_maintainer_header") {
            Text(
              text = "Maintainer",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
          }
          item(key = "whats_new_maintainer_info") {
            MaintainerSection()
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          androidx.compose.material3.Button(
            onClick = onDismiss,
            shape = racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape(16.dp, 60),
          ) {
            Text(stringResource(android.R.string.ok))
          }
        }
      }
    }
  }
}

@Composable
fun MaintainerSection(modifier: Modifier = Modifier) {
  val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
  val annotated =
    buildAnnotatedString {
      append("Maintained by ")
      withStyle(
        SpanStyle(
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold,
        )
      ) {
        append("@${neko.music.app.config.NekoUpdateConfig.GITHUB_OWNER}")
      }
    }
  Row(
    modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = "•",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.primary,
      fontWeight = FontWeight.Bold,
    )
    @Suppress("DEPRECATION")
    ClickableText(
      text = annotated,
      style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
      modifier = Modifier.weight(1f),
      onClick = {
        uriHandler.openUri(neko.music.app.config.NekoUpdateConfig.DEVELOPER_GITHUB_PROFILE_URL)
      },
    )
  }
}

@Composable
fun ContributorsSection(
  contributors: List<ReleaseContributor>,
  modifier: Modifier = Modifier,
) {
  val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    contributors.forEach { contributor ->
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "•",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold,
        )
        val annotated =
          buildAnnotatedString {
            withStyle(
              SpanStyle(
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
              )
            ) {
              append("@${contributor.username}: ")
            }
            append(contributor.description)
          }
        @Suppress("DEPRECATION")
        ClickableText(
          text = annotated,
          style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
          modifier = Modifier.weight(1f),
          onClick = { uriHandler.openUri(contributor.profileUrl) },
        )
      }
    }
  }
}

suspend fun fetchReleaseHistory(): List<CategorizedReleaseNotes> =
  withContext(Dispatchers.IO) {
    val byVersion = linkedMapOf<String, CategorizedReleaseNotes>()

    // 1. Fetch historical CHANGELOG.md from main so older releases remain accessible
    try {
      val markdown =
        openTimedStream(neko.music.app.config.NekoUpdateConfig.changelogMarkdownUrl("main"))
          .bufferedReader()
          .use { it.readText() }
      parseAllChangelogVersions(markdown).forEach { entry ->
        byVersion[entry.version.removePrefix("v").removePrefix("b").trim()] = entry
      }
    } catch (_: Exception) {}

    // 2. Merge GitHub Releases API metadata (author/date/releaseUrl + non-generic body)
    if (neko.music.app.config.NekoUpdateConfig.isConfigured) {
      try {
        val releasesJson =
          openTimedStream(neko.music.app.config.NekoUpdateConfig.ALL_RELEASES_API_URL)
            .bufferedReader()
            .use { it.readText() }
        val releases = JSONArray(releasesJson)
        for (i in 0 until releases.length()) {
          val rel = releases.getJSONObject(i)
          if (rel.optBoolean("draft", false)) continue
          val tag = rel.optString("tag_name", "").trim()
          val cleanVer = tag.removePrefix("v").removePrefix("b").trim()
          if (cleanVer.isBlank()) continue
          val releaseUrl =
            rel.optString("html_url").takeIf { it.isNotBlank() }
              ?: neko.music.app.config.NekoUpdateConfig.releasePageUrl(tag)
          val publishedAt = rel.optString("published_at", "").let {
            if (it.isNotBlank()) formatGitHubDate(it) else ""
          }
          val body = rel.optString("body", "")
          val existing = byVersion[cleanVer]
          if (existing != null) {
            byVersion[cleanVer] =
              existing.copy(
                releaseUrl = releaseUrl,
                publishedAt = publishedAt.ifBlank { existing.publishedAt },
              )
          } else if (!isGenericReleaseBody(body)) {
            val (desc, secs) = parseMarkdownToSections(body)
            byVersion[cleanVer] =
              buildCategorizedReleaseNotes(
                version = cleanVer,
                description = desc ?: body.takeIf { secs.isEmpty() },
                sections = secs,
                releaseUrl = releaseUrl,
                publishedAt = publishedAt,
              )
          }
        }
      } catch (_: Exception) {}
    }

    byVersion.values.toList()
  }

internal fun isGenericReleaseBody(body: String): Boolean {
  val trimmed = body.trim()
  if (trimmed.isBlank()) return true
  if (
    trimmed.contains("See the commit history", ignoreCase = true) ||
      trimmed.contains("CHANGELOG.md for details", ignoreCase = true)
  ) {
    return true
  }
  val (desc, sections) = parseMarkdownToSections(trimmed)
  val nonDownloadSections =
    sections.filterNot {
      it.title.equals("Downloads", ignoreCase = true) ||
        it.title.equals("Assets", ignoreCase = true)
    }
  val hasMeaningfulDesc =
    !desc.isNullOrBlank() &&
      !desc.lines().all { line ->
        val l = line.trim()
        l.isBlank() ||
          l.startsWith("## ") ||
          l.startsWith("**Full Changelog**:", ignoreCase = true)
      }
  return nonDownloadSections.isEmpty() && !hasMeaningfulDesc
}

internal fun fetchChangelogFromRepoMarkdown(tag: String): Pair<String?, List<ChangelogSection>> {
  val refsToTry = listOf(tag, "main").distinct()
  for (ref in refsToTry) {
    try {
      val markdown =
        openTimedStream(neko.music.app.config.NekoUpdateConfig.changelogMarkdownUrl(ref))
          .bufferedReader()
          .use { it.readText() }
      val extracted = extractChangelogForVersionFromMarkdown(markdown, tag)
      if (extracted.first != null || extracted.second.isNotEmpty()) {
        return extracted
      }
    } catch (_: Exception) {
      // Try next ref
    }
  }
  return Pair(null, emptyList())
}

internal fun extractChangelogForVersionFromMarkdown(
  markdown: String,
  targetVersion: String,
): Pair<String?, List<ChangelogSection>> {
  val cleanVersion = targetVersion.removePrefix("v").removePrefix("b").trim()
  if (cleanVersion.isBlank()) return Pair(null, emptyList())

  val lines = markdown.lines()
  val headerRegex =
    Regex("^##\\s+\\[?v?${Regex.escape(cleanVersion)}\\]?(?:\\s|$|-).*", RegexOption.IGNORE_CASE)
  val startIndex = lines.indexOfFirst { headerRegex.matches(it.trim()) }
  if (startIndex == -1) return Pair(null, emptyList())

  val sectionLines = mutableListOf<String>()
  for (i in (startIndex + 1) until lines.size) {
    val line = lines[i]
    val trimmed = line.trim()
    if (trimmed.startsWith("## ") || trimmed == "---") break
    sectionLines.add(line)
  }

  val sectionBody = sectionLines.joinToString("\n").trim()
  if (sectionBody.isBlank()) return Pair(null, emptyList())

  val (parsedDesc, parsedSections) = parseMarkdownToSections(sectionBody)
  return Pair(parsedDesc ?: sectionBody.takeIf { parsedSections.isEmpty() }, parsedSections)
}

fun parseReleaseDownloadAssets(assetsArray: JSONArray?): List<ReleaseDownloadAsset> {
  if (assetsArray == null) return emptyList()
  val list = mutableListOf<ReleaseDownloadAsset>()
  for (i in 0 until assetsArray.length()) {
    val obj = assetsArray.optJSONObject(i) ?: continue
    val name = obj.optString("name", "")
    val url = obj.optString("browser_download_url", "")
    val size = obj.optLong("size", 0L)
    if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
      list.add(ReleaseDownloadAsset(name = name, downloadUrl = url, sizeBytes = size))
    }
  }
  return list.sortedBy { asset ->
    when {
      asset.name.contains("arm64", ignoreCase = true) -> 0
      asset.name.contains("universal", ignoreCase = true) -> 1
      else -> 2
    }
  }
}

@Composable
fun MobileReleaseDownloadsSection(
  assets: List<ReleaseDownloadAsset>,
  releaseUrl: String,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = "Downloads",
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.primary,
    )

    if (assets.isNotEmpty()) {
      assets.forEach { asset ->
        val label =
          when {
            asset.name.contains("arm64", ignoreCase = true) -> "Download ARM64 APK"
            asset.name.contains("universal", ignoreCase = true) -> "Download Universal APK"
            else -> "Download ${asset.name}"
          }
        val sizeText =
          if (asset.sizeBytes > 0L) {
            String.format(java.util.Locale.US, "%.1f MB", asset.sizeBytes / (1024.0 * 1024.0))
          } else {
            ""
          }
        val archHint =
          when {
            asset.name.contains("arm64", ignoreCase = true) -> "Recommended for most devices"
            asset.name.contains("universal", ignoreCase = true) -> "All architectures"
            else -> asset.name
          }
        val subtitle = if (sizeText.isNotEmpty()) "$archHint • $sizeText" else archHint

        Surface(
          onClick = {
            ContextCompat.startActivity(
              context,
              Intent(Intent.ACTION_VIEW, Uri.parse(asset.downloadUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              },
              null,
            )
          },
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              painter = painterResource(R.drawable.download),
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
              )
            }
          }
        }
      }
    } else if (releaseUrl.isNotBlank()) {
      Surface(
        onClick = {
          ContextCompat.startActivity(
            context,
            Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)).apply {
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            null,
          )
        },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            painter = painterResource(R.drawable.download),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = "Open Release Downloads",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
    }
  }
}

fun String.extractUrls(): List<Pair<IntRange, String>> {
  val urlPattern =
    Pattern.compile("(?:^|[\\s])((https?://|www\\.|pic\\.)[\\w-]+(\\.[\\w-]+)+([/?].*)?)")
  val matcher = urlPattern.matcher(this)
  val urlList = mutableListOf<Pair<IntRange, String>>()

  while (matcher.find()) {
    val url = matcher.group(1)?.trim() ?: continue
    val range = IntRange(matcher.start(1), matcher.end(1) - 1)

    val fullUrl = if (url.startsWith("http")) url else "https://$url"
    urlList.add(range to fullUrl)
  }

  return urlList
}
