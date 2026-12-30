package neko.music.app.playback

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import androidx.core.net.toUri
import androidx.datastore.preferences.core.preferencesOf
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.runBlocking
import neko.music.app.constants.AutoBackupDirectoryUriKey
import neko.music.app.constants.ExportDirectoryUriKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadHelperTest {
  private lateinit var context: Context
  private lateinit var storageRoot: File

  @Before
  fun setUp() {
    DownloadPromptController.resetForTest()
    ShadowToast.reset()
    context = RuntimeEnvironment.getApplication()
    DownloadPromptController.init(context)
    storageRoot = File(context.cacheDir, "test_storage_${System.nanoTime()}").apply { mkdirs() }
    File(context.filesDir, "download_folder_manifest.json").delete()
  }

  @After
  fun tearDown() {
    DownloadPromptController.resetForTest()
    ShadowToast.reset()
    File(context.filesDir, "download_folder_manifest.json").delete()
    storageRoot.deleteRecursively()
  }

  @Test
  fun sanitizeFolderName_stripsReservedCharsAndNavigationSegments() {
    assertEquals("My_Playlist _ Chill", DownloadHelper.sanitizeFolderName("My/Playlist : Chill"))
    assertEquals("", DownloadHelper.sanitizeFolderName(".."))
    assertEquals("", DownloadHelper.sanitizeFolderName("   "))
    assertEquals("Favorites", DownloadHelper.sanitizeFolderName("Favorites..."))
  }

  @Test
  fun resolveStorageDirectoryUri_prefersExportUriThenFallsBackToAutoBackup() {
    val exportSet =
      preferencesOf(
        ExportDirectoryUriKey to "content://storage/export",
        AutoBackupDirectoryUriKey to "content://storage/backup",
      )
    assertEquals("content://storage/export", DownloadHelper.resolveStorageDirectoryUri(exportSet))

    val onlyBackup = preferencesOf(AutoBackupDirectoryUriKey to "content://storage/backup")
    assertEquals("content://storage/backup", DownloadHelper.resolveStorageDirectoryUri(onlyBackup))
  }

  @Test
  fun singleSongDownload_emitsAndroidToastOnStartAndCompletionWithoutDuplicates() {
    DownloadPromptController.onSongDownloadStarted(songId = "s1", songTitle = "Starlight")
    // Duplicate start must be ignored.
    DownloadPromptController.onSongDownloadStarted(songId = "s1", songTitle = "Starlight")
    shadowOf(Looper.getMainLooper()).idle()

    assertEquals("Downloading Starlight...", ShadowToast.getTextOfLatestToast())
    assertEquals(1, ShadowToast.shownToastCount())

    DownloadPromptController.onSongExoDownloadCompleted(
      songId = "s1",
      songTitle = "Starlight",
      willExportToStorage = false,
    )
    shadowOf(Looper.getMainLooper()).idle()

    assertEquals("Download completed: Starlight", ShadowToast.getTextOfLatestToast())
    assertEquals(2, ShadowToast.shownToastCount())
    assertTrue(DownloadPromptController.currentFlash.value!!.isCompleted)
  }

  @Test
  fun playlistDownload_suppressesPerSongToastsAndCompletesOnlyAfterAllSongsFinish() {
    DownloadPromptController.onPlaylistDownloadStarted(
      playlistName = "Night Drive",
      downloadIds = setOf("a", "b"),
      exportIds = setOf("a", "b"),
    )
    shadowOf(Looper.getMainLooper()).idle()

    assertEquals("Downloading playlist: Night Drive...", ShadowToast.getTextOfLatestToast())
    assertEquals(1, ShadowToast.shownToastCount())

    // Individual song start/completion within playlist must stay silent.
    DownloadPromptController.onSongDownloadStarted("a", "Track A")
    DownloadPromptController.onSongExoDownloadCompleted("a", "Track A", willExportToStorage = true)
    DownloadPromptController.onSongExportCompleted("a", "Track A")
    DownloadPromptController.onSongDownloadStarted("b", "Track B")
    DownloadPromptController.onSongExoDownloadCompleted("b", "Track B", willExportToStorage = true)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(1, ShadowToast.shownToastCount())

    // Final export completes the whole playlist.
    DownloadPromptController.onSongExportCompleted("b", "Track B")
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Playlist downloaded: Night Drive", ShadowToast.getTextOfLatestToast())
    assertEquals(2, ShadowToast.shownToastCount())
    assertTrue(DownloadPromptController.currentFlash.value!!.isCompleted)
  }

  @Test
  fun playlistDownload_cancelledOrFailedNeverReportsPlaylistDownloaded() {
    DownloadPromptController.onPlaylistDownloadStarted(
      playlistName = "Workout",
      downloadIds = setOf("x", "y"),
      exportIds = emptySet(),
    )
    shadowOf(Looper.getMainLooper()).idle()

    DownloadPromptController.onSongExoDownloadCompleted("x", "Track X", willExportToStorage = false)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Downloading playlist: Workout...", ShadowToast.getTextOfLatestToast())

    DownloadPromptController.onSongDownloadFailedOrCancelled("y", "Track Y", cancelled = true)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Download cancelled: Workout", ShadowToast.getTextOfLatestToast())
    val errFlash = DownloadPromptController.currentFlash.value!!
    assertTrue(errFlash.isError)
    assertFalse(errFlash.isCompleted)
  }

  @Test
  fun folderManifest_detectsDeletedPlaylistFolderWhileKeepingStillPresentTracks() {
    val downloadsDir = File(storageRoot, "downloads").apply { mkdirs() }
    val chillDir = File(downloadsDir, "Chill Mix").apply { mkdirs() }
    val sharedTrack = File(chillDir, "Shared Song.mp3").apply { writeText("mp3") }
    val deletedOnlyTrack = File(chillDir, "Only Chill.mp3").apply { writeText("mp3") }
    assertTrue(sharedTrack.exists() && deletedOnlyTrack.exists())

    // Shared song also exists as a standalone download directly in downloads/.
    File(downloadsDir, "Shared Song.mp3").writeText("mp3")

    DownloadFolderManifest.recordPlaylistTrack(context, "Chill Mix", "song_shared", "Shared Song.mp3")
    DownloadFolderManifest.recordPlaylistTrack(context, "Chill Mix", "song_only", "Only Chill.mp3")
    DownloadFolderManifest.recordStandaloneTrack(context, "song_shared", "Shared Song.mp3")

    // User manually deletes the playlist folder via file manager.
    chillDir.deleteRecursively()

    val deletedIds =
      DownloadFolderManifest.findDeletedExternalDownloads(context, storageRoot.toUri().toString())
    assertEquals(setOf("song_only"), deletedIds)
  }

  @Test
  fun userInitiatedPlaylistDelete_suppressesCancelledToastAndShowsDeletedPlaylistAndDeletesFolder() {
    val downloadsDir = File(storageRoot, "downloads").apply { mkdirs() }
    val chillDir = File(downloadsDir, "Chill Mix").apply { mkdirs() }
    File(chillDir, "Track 1.mp3").writeText("mp3")
    DownloadFolderManifest.recordPlaylistTrack(context, "Chill Mix", "t1", "Track 1.mp3")

    DownloadPromptController.onPlaylistDownloadStarted(
      playlistName = "Chill Mix",
      downloadIds = setOf("t1"),
      exportIds = setOf("t1"),
    )
    shadowOf(Looper.getMainLooper()).idle()

    // Simulate user deleting the playlist/download cleanly.
    DownloadPromptController.markUserInitiatedRemoval(listOf("t1"), playlistName = "Chill Mix")
    DownloadFolderManifest.deletePlaylistFolder(context, storageRoot.toUri().toString(), "Chill Mix")
    // Subsequent removal callback from DownloadManager/AudioExportService must NOT show "Download cancelled".
    DownloadPromptController.onSongDownloadFailedOrCancelled("t1", "Track 1", cancelled = true)
    DownloadPromptController.showDeletedPlaylistToast("Chill Mix")
    shadowOf(Looper.getMainLooper()).idle()

    assertFalse(chillDir.exists())
    assertEquals("Deleted playlist: Chill Mix", ShadowToast.getTextOfLatestToast())
    assertFalse(ShadowToast.getTextOfLatestToast().contains("cancelled", ignoreCase = true))
  }

  @Test
  fun userInitiatedSongDelete_suppressesCancelledToastAndShowsDeletedSong() {
    val downloadsDir = File(storageRoot, "downloads").apply { mkdirs() }
    val songFile = File(downloadsDir, "Midnight.mp3").apply { writeText("mp3") }
    DownloadFolderManifest.recordStandaloneTrack(context, "s9", "Midnight.mp3")

    DownloadPromptController.onSongDownloadStarted("s9", "Midnight")
    DownloadPromptController.markUserInitiatedRemoval(listOf("s9"))
    DownloadFolderManifest.deleteStandaloneFile(context, storageRoot.toUri().toString(), "s9", "Midnight")
    DownloadPromptController.onSongDownloadFailedOrCancelled("s9", "Midnight", cancelled = true)
    DownloadPromptController.showDeletedSongToast("Midnight")
    shadowOf(Looper.getMainLooper()).idle()

    assertFalse(songFile.exists())
    assertEquals("Deleted: Midnight", ShadowToast.getTextOfLatestToast())
  }

  @Test
  fun playlistDownload_completesImmediatelyOnExoCompletionWithoutWaitingForExport() {
    DownloadPromptController.onPlaylistDownloadStarted(
      playlistName = "Spotify liked songs",
      downloadIds = setOf("s1", "s2"),
      exportIds = emptySet(),
    )
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Downloading playlist: Spotify liked songs...", ShadowToast.getTextOfLatestToast())

    DownloadPromptController.onSongExoDownloadCompleted("s1", "Song 1", willExportToStorage = false)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(1, ShadowToast.shownToastCount())

    DownloadPromptController.onSongExoDownloadCompleted("s2", "Song 2", willExportToStorage = false)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Playlist downloaded: Spotify liked songs", ShadowToast.getTextOfLatestToast())
    assertEquals(2, ShadowToast.shownToastCount())
  }

  @Test
  fun trailingExportCompletionAfterPlaylistDelete_doesNotShowDownloadCompletedToast() {
    DownloadPromptController.onPlaylistDownloadStarted(
      playlistName = "Spotify liked songs",
      downloadIds = setOf("s1"),
      exportIds = setOf("s1"),
    )
    shadowOf(Looper.getMainLooper()).idle()

    DownloadPromptController.markUserInitiatedRemoval(listOf("s1"), playlistName = "Spotify liked songs")
    DownloadPromptController.showDeletedPlaylistToast("Spotify liked songs")
    // Simulate a late export callback trying to fire after the playlist was deleted.
    DownloadPromptController.onSongExportCompleted("s1", "Song 1")
    shadowOf(Looper.getMainLooper()).idle()

    assertEquals("Deleted playlist: Spotify liked songs", ShadowToast.getTextOfLatestToast())
    assertEquals(2, ShadowToast.shownToastCount())
  }

  @Test
  fun individualSongExport_writesVerifiedAudioFileInDownloadsDirectoryAndDetectsZeroByteFile() =
    runBlocking {
      val sourceMp3 = File(context.cacheDir, "src_single.mp3").apply { writeBytes(ByteArray(256) { 7 }) }
      try {
        val fileName =
          DownloadHelper.writeAndVerifyExportFile(
            context = context,
            songId = "ind_1",
            safeTitle = "Single Track",
            targetDirectoryUri = storageRoot.toUri().toString(),
            subfolderName = null,
            sourceFile = sourceMp3,
          )
        DownloadFolderManifest.recordStandaloneTrack(context, "ind_1", fileName)

        val expectedFile = File(File(storageRoot, "downloads"), "Single Track.mp3")
        assertTrue(expectedFile.isFile)
        assertEquals(256L, expectedFile.length())
        assertTrue(
          DownloadHelper.isSongSavedInDownloadsRoot(
            context = context,
            targetDirectoryUri = storageRoot.toUri().toString(),
            songId = "ind_1",
            songTitle = "Single Track",
          )
        )

        // Corrupt 0-byte file must NOT be treated as saved.
        expectedFile.writeBytes(ByteArray(0))
        assertFalse(
          DownloadHelper.isSongSavedInDownloadsRoot(
            context = context,
            targetDirectoryUri = storageRoot.toUri().toString(),
            songId = "ind_1",
            songTitle = "Single Track",
          )
        )
      } finally {
        sourceMp3.delete()
      }
    }

  @Test
  fun oneSongPlaylistExport_createsPlaylistFolderInsteadOfRootDownload() = runBlocking {
    val sourceMp3 = File(context.cacheDir, "src_solo.mp3").apply { writeBytes(ByteArray(128) { 3 }) }
    try {
      val folderName = DownloadHelper.sanitizeFolderName("Solo Mix")
      val fileName =
        DownloadHelper.writeAndVerifyExportFile(
          context = context,
          songId = "solo_1",
          safeTitle = "Only Song",
          targetDirectoryUri = storageRoot.toUri().toString(),
          subfolderName = folderName,
          sourceFile = sourceMp3,
        )
      DownloadFolderManifest.recordPlaylistTrack(context, folderName, "solo_1", fileName)

      val playlistDir = File(File(storageRoot, "downloads"), "Solo Mix")
      val playlistSong = File(playlistDir, "Only Song.mp3")
      val wrongRootFile = File(File(storageRoot, "downloads"), "Only Song.mp3")

      assertTrue(playlistDir.isDirectory)
      assertTrue(playlistSong.isFile && playlistSong.length() == 128L)
      assertFalse(wrongRootFile.exists())
      assertTrue(
        DownloadHelper.isSongSavedInSubfolder(
          context = context,
          targetDirectoryUri = storageRoot.toUri().toString(),
          subfolderName = "Solo Mix",
          songId = "solo_1",
          songTitle = "Only Song",
        )
      )
    } finally {
      sourceMp3.delete()
    }
  }

  @Test
  fun sixSongPlaylistExport_writesAllSixAudioFilesIncludingDuplicateTitles() = runBlocking {
    val sourceMp3 = File(context.cacheDir, "src_six.mp3").apply { writeBytes(ByteArray(64) { 9 }) }
    try {
      val folderName = DownloadHelper.sanitizeFolderName("Six Pack")
      val tracks =
        listOf(
          "trk1" to "Track Alpha",
          "trk2" to "Track Beta",
          "trk3" to "Interlude",
          "trk4" to "Interlude",
          "trk5" to "Track Gamma",
          "trk6" to "Track Delta",
        )

      val writtenNames =
        tracks.map { (id, title) ->
          val safeTitle = DownloadHelper.sanitizeFileName(title, id)
          val name =
            DownloadHelper.writeAndVerifyExportFile(
              context = context,
              songId = id,
              safeTitle = safeTitle,
              targetDirectoryUri = storageRoot.toUri().toString(),
              subfolderName = folderName,
              sourceFile = sourceMp3,
            )
          DownloadFolderManifest.recordPlaylistTrack(context, folderName, id, name)
          name
        }

      val playlistDir = File(File(storageRoot, "downloads"), "Six Pack")
      val physicalFiles = playlistDir.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty()

      assertEquals(6, writtenNames.distinct().size)
      assertEquals(6, physicalFiles.size)
      tracks.forEach { (id, title) ->
        assertTrue(
          "Expected $title ($id) to exist in playlist folder",
          DownloadHelper.isSongSavedInSubfolder(
            context = context,
            targetDirectoryUri = storageRoot.toUri().toString(),
            subfolderName = "Six Pack",
            songId = id,
            songTitle = title,
          ),
        )
      }
    } finally {
      sourceMp3.delete()
    }
  }

  @Test
  fun fileExport_zeroByteCopyFailsAndLeavesNoOutputFile() = runBlocking {
    val sourceMp3 = File(context.cacheDir, "src_zero.mp3").apply { writeBytes(ByteArray(32) { 1 }) }
    try {
      var failed = false
      try {
        DownloadHelper.writeAndVerifyExportFile(
          context = context,
          songId = "zero_file",
          safeTitle = "Empty Track",
          targetDirectoryUri = storageRoot.toUri().toString(),
          subfolderName = null,
          sourceFile = sourceMp3,
          copyFn = { _, _ -> 0L },
        )
      } catch (_: IllegalStateException) {
        failed = true
      }

      assertTrue(failed)
      val expectedFile = File(File(storageRoot, "downloads"), "Empty Track.mp3")
      assertFalse(expectedFile.exists())
    } finally {
      sourceMp3.delete()
    }
  }

  private fun setupFakeSafProvider(safBackingDir: File) {
    FakeSafDocumentsProvider.rootDir = safBackingDir
    val providerInfo =
      ProviderInfo().apply {
        authority = FakeSafDocumentsProvider.AUTHORITY
        applicationInfo = context.applicationInfo
        exported = true
        grantUriPermissions = true
        readPermission = Manifest.permission.MANAGE_DOCUMENTS
        writePermission = Manifest.permission.MANAGE_DOCUMENTS
      }
    shadowOf(context as Application).grantPermissions(Manifest.permission.MANAGE_DOCUMENTS)
    Robolectric.buildContentProvider(TestSafContentProvider::class.java).create(providerInfo)
    val treeUri =
      DocumentsContract.buildTreeDocumentUri(FakeSafDocumentsProvider.AUTHORITY, "root")
    context.grantUriPermission(
      context.packageName,
      treeUri,
      Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
    )
  }

  @Test
  fun safExport_succeedsWhenRootCanWriteIsFalseAndColumnSizeIsZero() = runBlocking {
    val safBackingDir = File(context.cacheDir, "saf_backing_${System.nanoTime()}").apply { mkdirs() }
    setupFakeSafProvider(safBackingDir)

    val sourceMp3 = File(context.cacheDir, "src_saf.mp3").apply { writeBytes(ByteArray(192) { 5 }) }
    try {
      val treeUri =
        DocumentsContract.buildTreeDocumentUri(FakeSafDocumentsProvider.AUTHORITY, "root")
      val writtenName =
        DownloadHelper.writeAndVerifyExportFile(
          context = context,
          songId = "saf_1",
          safeTitle = "SAF Track",
          targetDirectoryUri = treeUri.toString(),
          subfolderName = null,
          sourceFile = sourceMp3,
        )

      assertEquals("SAF Track.mp3", writtenName)
      val exported = File(File(safBackingDir, "downloads"), "SAF Track.mp3")
      assertTrue(exported.isFile)
      assertEquals(192L, exported.length())
    } finally {
      sourceMp3.delete()
      safBackingDir.deleteRecursively()
      FakeSafDocumentsProvider.rootDir = null
    }
  }

  @Test
  fun safExport_playlistSubfolder_succeedsWithZeroFlagsAndZeroColumnSize() = runBlocking {
    val safBackingDir = File(context.cacheDir, "saf_pl_${System.nanoTime()}").apply { mkdirs() }
    setupFakeSafProvider(safBackingDir)

    val sourceMp3 = File(context.cacheDir, "src_saf_pl.mp3").apply { writeBytes(ByteArray(160) { 4 }) }
    try {
      val treeUri =
        DocumentsContract.buildTreeDocumentUri(FakeSafDocumentsProvider.AUTHORITY, "root")
      val writtenName =
        DownloadHelper.writeAndVerifyExportFile(
          context = context,
          songId = "saf_pl_1",
          safeTitle = "Playlist Track",
          targetDirectoryUri = treeUri.toString(),
          subfolderName = "Road Trip",
          sourceFile = sourceMp3,
        )

      assertEquals("Playlist Track.mp3", writtenName)
      val exported = File(File(File(safBackingDir, "downloads"), "Road Trip"), "Playlist Track.mp3")
      assertTrue(exported.isFile)
      assertEquals(160L, exported.length())
    } finally {
      sourceMp3.delete()
      safBackingDir.deleteRecursively()
      FakeSafDocumentsProvider.rootDir = null
    }
  }

  @Test
  fun safExport_zeroByteWriteFailsAndDeletesCreatedDocument() = runBlocking {
    val safBackingDir = File(context.cacheDir, "saf_zero_${System.nanoTime()}").apply { mkdirs() }
    setupFakeSafProvider(safBackingDir)

    val sourceMp3 = File(context.cacheDir, "src_saf_zero.mp3").apply { writeBytes(ByteArray(64) { 2 }) }
    try {
      val treeUri =
        DocumentsContract.buildTreeDocumentUri(FakeSafDocumentsProvider.AUTHORITY, "root")
      var errorMsg = ""
      try {
        DownloadHelper.writeAndVerifyExportFile(
          context = context,
          songId = "saf_zero",
          safeTitle = "Broken SAF Track",
          targetDirectoryUri = treeUri.toString(),
          subfolderName = null,
          sourceFile = sourceMp3,
          copyFn = { _, _ -> 0L },
        )
      } catch (e: IllegalStateException) {
        errorMsg = e.message.orEmpty()
      }

      assertTrue("Expected 0-byte failure, got: $errorMsg", errorMsg.contains("0 bytes"))
      val exported = File(File(safBackingDir, "downloads"), "Broken SAF Track.mp3")
      assertFalse(exported.exists())
    } finally {
      sourceMp3.delete()
      safBackingDir.deleteRecursively()
      FakeSafDocumentsProvider.rootDir = null
    }
  }

  @Test
  fun failureNotifications_surfaceEvenWhenNotActive_deduplicate_andPreserveCancelSeparation() {
    // Non-active cancellation remains suppressed.
    DownloadPromptController.onSongDownloadFailedOrCancelled("s_cancel", "Ghost", cancelled = true)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(0, ShadowToast.shownToastCount())

    // Genuine export failure surfaces even when not in activeSingleStarted, and deduplicates.
    DownloadPromptController.onSongDownloadFailedOrCancelled("s_fail", "Real Song", cancelled = false)
    DownloadPromptController.onSongDownloadFailedOrCancelled("s_fail", "Real Song", cancelled = false)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(1, ShadowToast.shownToastCount())
    assertEquals("Download failed: Real Song", ShadowToast.getTextOfLatestToast())

    // Starting a retry clears the failure dedup guard.
    DownloadPromptController.onSongDownloadStarted("s_fail", "Real Song")
    DownloadPromptController.onSongDownloadFailedOrCancelled("s_fail", "Real Song", cancelled = false)
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(3, ShadowToast.shownToastCount())
    assertEquals("Download failed: Real Song", ShadowToast.getTextOfLatestToast())
  }

  @Test
  fun audioExportServiceStart_dispatchesForegroundServiceIntentWithExpectedExtras() {
    val app = context as Application
    shadowOf(app).clearStartedServices()

    AudioExportService.start(
      context = app,
      songId = "fg_1",
      songTitle = "Foreground Track",
      songArtist = "Artist",
      songAlbum = "Album",
      artworkUrl = "",
      targetDirectoryUri = storageRoot.toUri().toString(),
      subfolderName = null,
      notifyPrompt = false,
    )

    val startedIntent = shadowOf(app).nextStartedService
    assertEquals(AudioExportService::class.java.name, startedIntent?.component?.className)
    assertEquals("fg_1", startedIntent?.getStringExtra("extra_song_id"))
    assertEquals("Foreground Track", startedIntent?.getStringExtra("extra_song_title"))
    assertFalse(startedIntent?.getBooleanExtra("extra_notify_prompt", true) ?: true)
  }

  @Test
  fun singleSongDownload_waitsForExportBeforeCompletingWhenWillExportToStorageIsTrue() {
    DownloadPromptController.onSongDownloadStarted(songId = "exp_1", songTitle = "Fast Track")
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Downloading Fast Track...", ShadowToast.getTextOfLatestToast())
    assertEquals(1, ShadowToast.shownToastCount())

    DownloadPromptController.onSongExoDownloadCompleted(
      songId = "exp_1",
      songTitle = "Fast Track",
      willExportToStorage = true,
    )
    shadowOf(Looper.getMainLooper()).idle()
    // Still only start toast shown until physical export finishes.
    assertEquals(1, ShadowToast.shownToastCount())

    DownloadPromptController.onSongExportCompleted(songId = "exp_1", songTitle = "Fast Track")
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals("Download completed: Fast Track", ShadowToast.getTextOfLatestToast())
    assertEquals(2, ShadowToast.shownToastCount())
    assertTrue(DownloadPromptController.currentFlash.value!!.isCompleted)
  }

  @Test
  fun copyCachedAudio_readsCompleteCachedEntryAndRejectsIncompleteCache() = runBlocking {
    val cacheDir = File(context.cacheDir, "test_dl_cache_${System.nanoTime()}").apply { mkdirs() }
    val dbProvider = StandaloneDatabaseProvider(context)
    val cache = SimpleCache(cacheDir, NoOpCacheEvictor(), dbProvider)
    val outFile = File(context.cacheDir, "cached_out_${System.nanoTime()}.m4a")
    val payload = ByteArray(1024) { (it % 127).toByte() }
    try {
      val dataSpec =
        DataSpec.Builder()
          .setUri("cached_1".toUri())
          .setKey("cached_1")
          .setPosition(0L)
          .setLength(payload.size.toLong())
          .build()
      val writeDataSource =
        CacheDataSource.Factory()
          .setCache(cache)
          .setUpstreamDataSourceFactory { ByteArrayDataSource(payload) }
          .createDataSource()
      CacheWriter(writeDataSource, dataSpec, null, null).cache()
      val mutations = ContentMetadataMutations().apply {
        ContentMetadataMutations.setContentLength(this, payload.size.toLong())
      }
      cache.applyContentMetadataMutations("cached_1", mutations)

      val copied = AudioExportService.copyCachedAudio(cache, "cached_1", null, outFile)
      assertTrue(copied)
      assertTrue(outFile.readBytes().contentEquals(payload))

      // Missing/incomplete song returns false without throwing.
      assertFalse(AudioExportService.copyCachedAudio(cache, "missing_song", 512L, outFile))
    } finally {
      cache.release()
      outFile.delete()
      cacheDir.deleteRecursively()
    }
  }
}

class TestSafContentProvider : ContentProvider() {
  private val delegate = FakeSafDocumentsProvider()

  override fun onCreate(): Boolean = true

  override fun attachInfo(context: Context?, info: ProviderInfo?) {
    super.attachInfo(context, info)
    delegate.attachInfo(context, info)
  }

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    selection: String?,
    selectionArgs: Array<out String>?,
    sortOrder: String?,
  ): Cursor? = delegate.query(uri, projection, Bundle.EMPTY, null)

  override fun query(
    uri: Uri,
    projection: Array<out String>?,
    queryArgs: Bundle?,
    cancellationSignal: CancellationSignal?,
  ): Cursor? = delegate.query(uri, projection, queryArgs ?: Bundle.EMPTY, cancellationSignal)

  override fun getType(uri: Uri): String? = delegate.getType(uri)

  override fun insert(uri: Uri, values: ContentValues?): Uri? = delegate.insert(uri, values)

  override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
    delegate.delete(uri, selection, selectionArgs)

  override fun update(
    uri: Uri,
    values: ContentValues?,
    selection: String?,
    selectionArgs: Array<out String>?,
  ): Int = delegate.update(uri, values, selection, selectionArgs)

  override fun call(method: String, arg: String?, extras: Bundle?): Bundle? =
    delegate.call(method, arg, extras)

  override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? =
    delegate.openFile(uri, mode)

  override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? =
    delegate.openAssetFile(uri, mode)
}

class FakeSafDocumentsProvider : DocumentsProvider() {
  companion object {
    const val AUTHORITY = "neko.music.app.test.saf"
    var rootDir: File? = null
  }

  private val defaultDocProjection =
    arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_MIME_TYPE,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_FLAGS,
      DocumentsContract.Document.COLUMN_SIZE,
      DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )

  override fun onCreate(): Boolean = true

  private fun resolveFile(documentId: String): File {
    val base = rootDir ?: throw FileNotFoundException("No root dir")
    return if (documentId == "root") base else File(base, documentId)
  }

  private fun toDocumentId(file: File): String {
    val base = rootDir ?: throw FileNotFoundException("No root dir")
    if (file == base) return "root"
    return file.relativeTo(base).invariantSeparatorsPath
  }

  private fun addRow(cursor: MatrixCursor, cols: Array<out String>, file: File) {
    val docId = toDocumentId(file)
    val mime = if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "audio/mpeg"
    // Intentionally report 0 flags (so DocumentFile.canWrite() returns false)
    // and 0 size (to simulate SAF providers with stale/zero COLUMN_SIZE).
    val row = cursor.newRow()
    cols.forEach { col ->
      when (col) {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID -> row.add(docId)
        DocumentsContract.Document.COLUMN_MIME_TYPE -> row.add(mime)
        DocumentsContract.Document.COLUMN_DISPLAY_NAME -> row.add(file.name)
        DocumentsContract.Document.COLUMN_FLAGS -> row.add(0)
        DocumentsContract.Document.COLUMN_SIZE -> row.add(0L)
        DocumentsContract.Document.COLUMN_LAST_MODIFIED -> row.add(file.lastModified())
        else -> row.add(null)
      }
    }
  }

  override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
    val parent = resolveFile(parentDocumentId).canonicalFile
    val child = resolveFile(documentId).canonicalFile
    return child == parent || child.path.startsWith(parent.path + File.separator)
  }

  override fun queryRoots(projection: Array<out String>?): Cursor =
    MatrixCursor(projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID))

  override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
    val file = resolveFile(documentId)
    if (!file.exists()) throw FileNotFoundException(documentId)
    val cols = projection ?: defaultDocProjection
    return MatrixCursor(cols).also { addRow(it, cols, file) }
  }

  override fun queryChildDocuments(
    parentDocumentId: String,
    projection: Array<out String>?,
    sortOrder: String?,
  ): Cursor {
    val parent = resolveFile(parentDocumentId)
    val cols = projection ?: defaultDocProjection
    val cursor = MatrixCursor(cols)
    parent.listFiles()?.forEach { addRow(cursor, cols, it) }
    return cursor
  }

  override fun createDocument(
    parentDocumentId: String,
    mimeType: String,
    displayName: String,
  ): String {
    val parent = resolveFile(parentDocumentId)
    val target = File(parent, displayName)
    if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
      target.mkdirs()
    } else {
      target.parentFile?.mkdirs()
      target.createNewFile()
    }
    return toDocumentId(target)
  }

  override fun deleteDocument(documentId: String) {
    val target = resolveFile(documentId)
    if (target.isDirectory) target.deleteRecursively() else target.delete()
  }

  override fun openDocument(
    documentId: String,
    mode: String,
    signal: CancellationSignal?,
  ): ParcelFileDescriptor {
    val file = resolveFile(documentId)
    val pfdMode = ParcelFileDescriptor.parseMode(mode)
    return ParcelFileDescriptor.open(file, pfdMode)
  }
}
