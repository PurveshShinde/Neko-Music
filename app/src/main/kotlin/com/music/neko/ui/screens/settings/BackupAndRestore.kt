package neko.music.app.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.documentfile.provider.DocumentFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import neko.music.app.LocalPlayerAwareWindowInsets
import neko.music.app.R
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.AutoBackupEnabledKey
import neko.music.app.constants.AutoBackupFrequencyHoursKey
import neko.music.app.constants.ExportDirectoryUriKey
import neko.music.app.constants.LastAutoBackupErrorKey
import neko.music.app.constants.LastAutoBackupTimestampKey
import neko.music.app.db.entities.Song
import neko.music.app.ui.component.IconButton
import neko.music.app.ui.component.Material3SettingsGroup
import neko.music.app.ui.component.Material3SettingsItem
import neko.music.app.ui.menu.AddToPlaylistDialogOnline
import neko.music.app.ui.menu.CsvColumnMappingDialog
import neko.music.app.ui.menu.CsvImportProgressDialog
import neko.music.app.ui.menu.LoadingScreen
import neko.music.app.ui.utils.backToMain
import neko.music.app.utils.AutoBackupFrequency
import neko.music.app.utils.AutoBackupResult
import neko.music.app.utils.AutoBackupScheduler
import neko.music.app.utils.BackupCoordinator
import neko.music.app.utils.launchSafely
import neko.music.app.utils.rememberPreference
import neko.music.app.viewmodels.BackupRestoreViewModel
import neko.music.app.viewmodels.ConvertedSongLog
import neko.music.app.viewmodels.CsvImportState
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class BackupSubScreen {
  MAIN,
  IMPORT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupAndRestore(
  navController: NavController,
  scrollBehavior: TopAppBarScrollBehavior,
  viewModel: BackupRestoreViewModel = hiltViewModel(),
  highlightKey: String? = null,
) {
  var importedTitle by remember { mutableStateOf("") }
  val importedSongs = remember { mutableStateListOf<Song>() }
  var showChoosePlaylistDialogOnline by rememberSaveable { mutableStateOf(false) }

  var isProgressStarted by rememberSaveable { mutableStateOf(false) }

  var progressPercentage by rememberSaveable { mutableIntStateOf(0) }

  var csvImportState by remember { mutableStateOf<CsvImportState?>(null) }
  var showCsvColumnMapping by rememberSaveable { mutableStateOf(false) }
  var showCsvImportProgress by rememberSaveable { mutableStateOf(false) }
  var csvImportProgress by rememberSaveable { mutableIntStateOf(0) }
  val csvRecentLogs = remember { mutableStateListOf<ConvertedSongLog>() }
  var pendingCsvUri by remember { mutableStateOf<android.net.Uri?>(null) }

  val context = LocalContext.current
  val coroutineScope = rememberCoroutineScope()

  var autoBackupEnabled by rememberPreference(AutoBackupEnabledKey, false)
  var autoBackupFrequencyHours by
    rememberPreference(AutoBackupFrequencyHoursKey, AutoBackupFrequency.EVERY_24_HOURS.hours)
  var autoBackupDirectoryUri by rememberPreference(AutoBackupDirectoryUriKey, "")
  var exportDirectoryUri by rememberPreference(ExportDirectoryUriKey, "")
  val lastAutoBackupTimestamp by rememberPreference(LastAutoBackupTimestampKey, 0L)
  val lastAutoBackupError by rememberPreference(LastAutoBackupErrorKey, "")

  var showFrequencyDialog by rememberSaveable { mutableStateOf(false) }
  var isRunningAutoBackupNow by rememberSaveable { mutableStateOf(false) }
  var nextScheduledBackupMillis by remember { mutableStateOf<Long?>(null) }

  LaunchedEffect(autoBackupEnabled, autoBackupFrequencyHours, lastAutoBackupTimestamp) {
    nextScheduledBackupMillis =
      if (autoBackupEnabled) AutoBackupScheduler.getNextScheduledTimeMillis(context) else null
  }

  val autoBackupDirLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) {
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
          )
          autoBackupDirectoryUri = uri.toString()
          exportDirectoryUri = uri.toString()
          coroutineScope.launch(Dispatchers.IO) {
            runCatching { BackupCoordinator.ensureStorageSubfolders(context, uri) }
          }
        }.onFailure {
          Toast.makeText(context, "Unable to persist folder permission", Toast.LENGTH_SHORT).show()
        }
      }
    }

  val backupLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
      if (uri != null) {
        coroutineScope.launch { viewModel.backup(context, uri) }
      }
    }
  val restoreLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        coroutineScope.launch { viewModel.restore(context, uri) }
      }
    }
  val importPlaylistFromCsv =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      pendingCsvUri = uri
      coroutineScope.launch {
        val previewState = viewModel.previewCsvFile(context, uri)
        csvImportState = previewState
        showCsvColumnMapping = true
      }
    }
  val importM3uLauncherOnline =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      coroutineScope.launch {
        val result = viewModel.loadM3UOnline(context, uri)
        importedSongs.clear()
        importedSongs.addAll(result)

        if (importedSongs.isNotEmpty()) {
          showChoosePlaylistDialogOnline = true
        }
      }
    }

  var currentScreen by rememberSaveable { mutableStateOf(BackupSubScreen.MAIN) }

  BackHandler(enabled = currentScreen != BackupSubScreen.MAIN) {
    currentScreen = BackupSubScreen.MAIN
  }

  Crossfade(targetState = currentScreen, label = "BackupSubScreen") { screen ->
    Column(
      Modifier.windowInsetsPadding(
          LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Horizontal)
        )
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp)
    ) {
      Spacer(
        Modifier.windowInsetsPadding(
          LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Top)
        )
      )

      when (screen) {
        BackupSubScreen.MAIN -> {

          Spacer(modifier = Modifier.height(16.dp))

          Material3SettingsGroup(
            items =
              listOf(
                Material3SettingsItem(
                  title = { Text("Local Backup") },
                  description = { Text("Create a manual zip backup of your data") },
                  icon = painterResource(R.drawable.backup),
                  onClick = {
                    val formatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
                    backupLauncher.launchSafely(
                      "${context.getString(R.string.app_name)}_${
                                            LocalDateTime.now().format(formatter)
                                        }.backup",
                      context
                    )
                  }
                ),
                Material3SettingsItem(
                  title = { Text("Import") },
                  description = { Text("Restore data from backups or other sources") },
                  icon = painterResource(R.drawable.restore),
                  onClick = { currentScreen = BackupSubScreen.IMPORT }
                ),
                Material3SettingsItem(
                  title = { Text("Import from Spotify") },
                  description = { Text(stringResource(R.string.spotify_import_desc)) },
                  icon = painterResource(R.drawable.ic_spotify),
                  onClick = { navController.navigate("settings/spotify_import") }
                )
              )
          )

          Spacer(modifier = Modifier.height(16.dp))

          val frequencyLabel =
            when (autoBackupFrequencyHours) {
              AutoBackupFrequency.EVERY_12_HOURS.hours -> "Every 12 hours"
              AutoBackupFrequency.EVERY_24_HOURS.hours -> "Every 24 hours"
              AutoBackupFrequency.EVERY_7_DAYS.hours -> "Every 7 days"
              1 -> "Every 1 hour"
              else -> "Every $autoBackupFrequencyHours hours"
            }
          val directoryLabel =
            if (autoBackupDirectoryUri.isBlank()) {
              "Default app backup folder (autobackup)"
            } else {
              runCatching {
                  DocumentFile.fromTreeUri(context, Uri.parse(autoBackupDirectoryUri))?.name
                }
                .getOrNull() ?: autoBackupDirectoryUri
            }

          Material3SettingsGroup(
            title = "Automatic Backups",
            items =
              listOf(
                Material3SettingsItem(
                  title = { Text("Enable Automatic Backups") },
                  icon = painterResource(R.drawable.backup),
                  trailingContent = {
                    Switch(
                      checked = autoBackupEnabled,
                      onCheckedChange = { checked ->
                        autoBackupEnabled = checked
                        if (checked) {
                          AutoBackupScheduler.schedulePeriodic(context, autoBackupFrequencyHours)
                        } else {
                          AutoBackupScheduler.cancel(context)
                        }
                      }
                    )
                  },
                  onClick = {
                    val next = !autoBackupEnabled
                    autoBackupEnabled = next
                    if (next) {
                      AutoBackupScheduler.schedulePeriodic(context, autoBackupFrequencyHours)
                    } else {
                      AutoBackupScheduler.cancel(context)
                    }
                  }
                ),
                Material3SettingsItem(
                  title = { Text("Backup Frequency") },
                  description = { Text(frequencyLabel) },
                  icon = painterResource(R.drawable.sync),
                  enabled = autoBackupEnabled,
                  onClick = { showFrequencyDialog = true }
                ),
                Material3SettingsItem(
                  title = { Text("Backup Directory") },
                  description = { Text(directoryLabel) },
                  icon = painterResource(R.drawable.folder_managed),
                  onClick = { autoBackupDirLauncher.launchSafely(null, context) }
                ),
                Material3SettingsItem(
                  title = { Text("Back up now") },
                  description = {
                    Text(
                      if (isRunningAutoBackupNow) "Creating and validating backup..."
                      else "Create a timestamped automatic backup immediately"
                    )
                  },
                  icon = painterResource(R.drawable.backup),
                  enabled = !isRunningAutoBackupNow,
                  trailingContent =
                    if (isRunningAutoBackupNow) {
                      {
                        CircularProgressIndicator(
                          modifier = Modifier.size(20.dp),
                          strokeWidth = 2.dp
                        )
                      }
                    } else {
                      null
                    },
                  onClick = {
                    coroutineScope.launch {
                      isRunningAutoBackupNow = true
                      when (val result = viewModel.runAutomaticBackupNow()) {
                        is AutoBackupResult.Success -> {
                          Toast.makeText(
                              context,
                              "Backup saved: ${result.fileName}",
                              Toast.LENGTH_SHORT
                            )
                            .show()
                        }
                        is AutoBackupResult.Failure -> {
                          Toast.makeText(
                              context,
                              "Backup failed: ${result.message}",
                              Toast.LENGTH_LONG
                            )
                            .show()
                        }
                      }
                      if (autoBackupEnabled) {
                        nextScheduledBackupMillis =
                          AutoBackupScheduler.getNextScheduledTimeMillis(context)
                      }
                      isRunningAutoBackupNow = false
                    }
                  }
                )
              )
          )
        }
        BackupSubScreen.IMPORT -> {

          Spacer(modifier = Modifier.height(16.dp))

          Material3SettingsGroup(
            title = "Import Data",
            items =
              listOf(
                Material3SettingsItem(
                  title = { Text("Import from local file") },
                  icon = painterResource(R.drawable.restore),
                  onClick = {
                    restoreLauncher.launchSafely(arrayOf("application/octet-stream"), context)
                  }
                ),
                Material3SettingsItem(
                  title = { Text("Import 'm3u' Playlist") },
                  icon = painterResource(R.drawable.playlist_add),
                  onClick = { importM3uLauncherOnline.launchSafely(arrayOf("audio/*"), context) }
                ),
                Material3SettingsItem(
                  title = { Text("Import 'csv' Playlist") },
                  icon = painterResource(R.drawable.playlist_add),
                  onClick = {
                    importPlaylistFromCsv.launchSafely(
                      arrayOf(
                        "text/csv",
                        "text/comma-separated-values",
                        "application/csv",
                        "text/plain"
                      ),
                      context
                    )
                  }
                )
              )
          )
        }
      }

      Spacer(
        Modifier.windowInsetsPadding(
          LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Bottom)
        )
      )
    }
  }
  val titleRes =
    when (currentScreen) {
      BackupSubScreen.MAIN -> stringResource(R.string.backup_restore)
      BackupSubScreen.IMPORT -> "Import"
    }

  TopAppBar(
    title = { Text(titleRes) },
    navigationIcon = {
      IconButton(
        onClick = {
          if (currentScreen != BackupSubScreen.MAIN) {
            currentScreen = BackupSubScreen.MAIN
          } else {
            navController.navigateUp()
          }
        },
        onLongClick = navController::backToMain,
      ) {
        Icon(
          painterResource(R.drawable.arrow_back),
          contentDescription = null,
        )
      }
    }
  )

  AddToPlaylistDialogOnline(
    isVisible = showChoosePlaylistDialogOnline,
    allowSyncing = false,
    initialTextFieldValue = importedTitle,
    songs = importedSongs,
    onDismiss = { showChoosePlaylistDialogOnline = false },
    onProgressStart = { newVal -> isProgressStarted = newVal },
    onPercentageChange = { newPercentage -> progressPercentage = newPercentage }
  )

  LaunchedEffect(progressPercentage, isProgressStarted) {
    if (isProgressStarted && progressPercentage == 99) {
      delay(10000)
      if (progressPercentage == 99) {
        isProgressStarted = false
        progressPercentage = 0
      }
    }
  }

  LoadingScreen(
    isVisible = isProgressStarted,
    value = progressPercentage,
  )

  csvImportState?.let { state ->
    CsvColumnMappingDialog(
      isVisible = showCsvColumnMapping,
      csvState = state,
      onDismiss = {
        showCsvColumnMapping = false
        csvImportState = null
      },
      onConfirm = { mappingState ->
        showCsvColumnMapping = false
        csvImportState = mappingState
        pendingCsvUri?.let { uri ->
          showCsvImportProgress = true
          coroutineScope.launch(Dispatchers.Default) {
            val result =
              viewModel.importPlaylistFromCsv(
                context,
                uri,
                mappingState,
                onProgress = { progress -> csvImportProgress = progress },
                onLogUpdate = { logs ->
                  csvRecentLogs.clear()
                  csvRecentLogs.addAll(logs)
                },
              )
            importedSongs.clear()
            importedSongs.addAll(result)
            if (result.isNotEmpty()) {
              showCsvImportProgress = false
              csvImportProgress = 0
              csvRecentLogs.clear()
              showChoosePlaylistDialogOnline = true
            }
          }
        }
      },
    )
  }

  CsvImportProgressDialog(
    isVisible = showCsvImportProgress,
    progress = csvImportProgress,
    recentLogs = csvRecentLogs.toList(),
    onDismiss = {},
  )

  if (showFrequencyDialog) {
    val presetHours =
      listOf(
        AutoBackupFrequency.EVERY_12_HOURS.hours to "Every 12 hours",
        AutoBackupFrequency.EVERY_24_HOURS.hours to "Every 24 hours",
        AutoBackupFrequency.EVERY_7_DAYS.hours to "Every 7 days",
      )
    val isPreset = presetHours.any { it.first == autoBackupFrequencyHours }
    var customSelected by remember(showFrequencyDialog) { mutableStateOf(!isPreset) }
    var customHoursInput by
      remember(showFrequencyDialog) {
        mutableStateOf(if (!isPreset) autoBackupFrequencyHours.toString() else "6")
      }

    AlertDialog(
      onDismissRequest = { showFrequencyDialog = false },
      title = { Text("Backup Frequency") },
      text = {
        Column {
          presetHours.forEach { (hours, label) ->
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .clickable {
                    autoBackupFrequencyHours = hours
                    if (autoBackupEnabled) {
                      AutoBackupScheduler.schedulePeriodic(context, hours)
                    }
                    showFrequencyDialog = false
                  }
                  .padding(vertical = 8.dp),
              verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
              RadioButton(
                selected = !customSelected && autoBackupFrequencyHours == hours,
                onClick = {
                  autoBackupFrequencyHours = hours
                  if (autoBackupEnabled) {
                    AutoBackupScheduler.schedulePeriodic(context, hours)
                  }
                  showFrequencyDialog = false
                },
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(label, style = MaterialTheme.typography.bodyLarge)
            }
          }

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clickable { customSelected = true }
                .padding(vertical = 8.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
          ) {
            RadioButton(
              selected = customSelected,
              onClick = { customSelected = true },
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Custom (hours)", style = MaterialTheme.typography.bodyLarge)
          }

          if (customSelected) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
              value = customHoursInput,
              onValueChange = { value ->
                customHoursInput = value.filter { it.isDigit() }.take(4)
              },
              label = { Text("Interval in hours (min 1)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      },
      confirmButton = {
        if (customSelected) {
          TextButton(
            onClick = {
              val parsed = customHoursInput.toIntOrNull()?.coerceAtLeast(1)
              if (parsed != null) {
                autoBackupFrequencyHours = parsed
                if (autoBackupEnabled) {
                  AutoBackupScheduler.schedulePeriodic(context, parsed)
                }
                showFrequencyDialog = false
              } else {
                Toast.makeText(context, "Enter a valid number of hours (>= 1)", Toast.LENGTH_SHORT)
                  .show()
              }
            }
          ) {
            Text("Apply")
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { showFrequencyDialog = false }) { Text("Cancel") }
      },
    )
  }
}
