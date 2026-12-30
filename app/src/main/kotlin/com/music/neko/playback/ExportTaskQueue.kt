package neko.music.app.playback

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class ExportTaskQueue(
  private val scope: CoroutineScope,
  private val onIdle: () -> Unit,
  private val completionDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
  private data class QueuedExport(
    val songId: String,
    val job: Job,
  )

  private val jobs = ConcurrentHashMap<String, QueuedExport>()
  private val slots = Semaphore(1)
  val isIdle: Boolean get() = jobs.isEmpty()

  fun containsKey(key: String): Boolean = jobs.containsKey(key)

  fun submit(songId: String, export: suspend () -> Unit): Boolean =
    submit(key = songId, songId = songId, export = export)

  fun submit(key: String, songId: String, export: suspend () -> Unit): Boolean {
    val job = scope.launch(start = CoroutineStart.LAZY) {
      slots.withPermit { export() }
    }
    val entry = QueuedExport(songId = songId, job = job)
    if (jobs.putIfAbsent(key, entry) != null) {
      job.cancel()
      return false
    }
    job.invokeOnCompletion {
      scope.launch(NonCancellable + completionDispatcher) {
        if (jobs.remove(key, entry) && jobs.isEmpty()) onIdle()
      }
    }
    job.start()
    return true
  }

  fun cancelSongs(songIds: Set<String>) {
    if (songIds.isEmpty()) return
    jobs.values.forEach { entry ->
      if (entry.songId in songIds) {
        entry.job.cancel()
      }
    }
  }

  fun cancelAll() {
    jobs.values.forEach { it.job.cancel() }
  }
}
