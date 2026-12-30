package neko.music.app.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExportTaskQueueTest {
  @Test
  fun completingOneSongDoesNotStopTheRemainingAlbumExports() = runTest {
    var idleCalls = 0
    val release = CompletableDeferred<Unit>()
    val exported = mutableListOf<String>()
    val queue = ExportTaskQueue(this, { idleCalls++ }, StandardTestDispatcher(testScheduler))
    queue.submit("first") { release.await(); exported.add("first") }
    queue.submit("second") { exported.add("second") }
    runCurrent()

    assertEquals(emptyList<String>(), exported)
    assertEquals(0, idleCalls)
    release.complete(Unit)
    advanceUntilIdle()

    assertEquals(listOf("first", "second"), exported)
    assertEquals(1, idleCalls)
  }

  @Test
  fun cancellationStopsRunningAndQueuedExports() = runTest {
    var idleCalls = 0
    var secondStarted = false
    val neverFinish = CompletableDeferred<Unit>()
    val queue = ExportTaskQueue(this, { idleCalls++ }, StandardTestDispatcher(testScheduler))
    queue.submit("first") { neverFinish.await() }
    queue.submit("second") { secondStarted = true }
    runCurrent()
    queue.cancelAll()
    advanceUntilIdle()

    assertFalse(secondStarted)
    assertEquals(1, idleCalls)
  }

  @Test
  fun cancellationBeforeExportsStartStillClearsTheQueue() = runTest {
    var idleCalls = 0
    var exports = 0
    val queue = ExportTaskQueue(this, { idleCalls++ }, StandardTestDispatcher(testScheduler))
    queue.submit("first") { exports++ }
    queue.submit("second") { exports++ }
    queue.cancelAll()
    advanceUntilIdle()

    assertEquals(0, exports)
    assertEquals(1, idleCalls)
    assertTrue(queue.isIdle)
  }

  @Test
  fun duplicateRequestsOnlyExportEachSongOnce() = runTest {
    var exports = 0
    val queue = ExportTaskQueue(this, {}, StandardTestDispatcher(testScheduler))
    queue.submit("same") { exports++ }
    assertFalse(queue.submit("same") { exports++ })
    advanceUntilIdle()

    assertEquals(1, exports)
  }

  @Test
  fun cancelSongsStopsMatchingExportsEvenWithUnderscoreIdsWithoutAffectingOthers() = runTest {
    var idleCalls = 0
    val neverFinish = CompletableDeferred<Unit>()
    val exported = mutableListOf<String>()
    val queue = ExportTaskQueue(this, { idleCalls++ }, StandardTestDispatcher(testScheduler))
    queue.submit(key = "ab_12_Playlist", songId = "ab_12") { neverFinish.await() }
    queue.submit(key = "ab_Playlist", songId = "ab") { exported.add("ab") }
    queue.submit(key = "xy_99_Playlist", songId = "xy_99") { exported.add("xy_99") }
    runCurrent()

    queue.cancelSongs(setOf("ab_12", "xy_99"))
    advanceUntilIdle()

    assertEquals(listOf("ab"), exported)
    assertEquals(1, idleCalls)
    assertTrue(queue.isIdle)
  }

  @Test
  fun sixSongPlaylistProcessesAllSixSongsSequentiallyBeforeIdle() = runTest {
    var idleCalls = 0
    val exported = mutableListOf<String>()
    val queue = ExportTaskQueue(this, { idleCalls++ }, StandardTestDispatcher(testScheduler))
    val songs = (1..6).map { "song_$it" }

    songs.forEach { id ->
      assertTrue(queue.submit(key = "${id}_Six Pack", songId = id) { exported.add(id) })
      assertTrue(queue.containsKey("${id}_Six Pack"))
    }
    advanceUntilIdle()

    assertEquals(songs, exported)
    assertEquals(1, idleCalls)
    assertTrue(queue.isIdle)
  }
}
