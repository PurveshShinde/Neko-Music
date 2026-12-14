package neko.music.app.utils

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import neko.music.app.constants.AutoBackupEnabledKey
import neko.music.app.constants.AutoBackupFrequencyHoursKey
import timber.log.Timber

class AutoBackupWorker(
  appContext: Context,
  workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

  @EntryPoint
  @InstallIn(SingletonComponent::class)
  interface Dependencies {
    fun backupCoordinator(): BackupCoordinator
  }

  override suspend fun doWork(): Result {
    val enabled =
      runCatching {
          applicationContext.dataStore.data.first()[AutoBackupEnabledKey] ?: false
        }
        .getOrDefault(false)

    if (!enabled) {
      Timber.tag(TAG).d("Automatic backup is disabled; skipping worker execution")
      return Result.success()
    }

    val dependencies =
      EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
    return when (val outcome = dependencies.backupCoordinator().runAutomaticBackup()) {
      is AutoBackupResult.Success -> Result.success()
      is AutoBackupResult.Failure -> {
        if (outcome.retryable && runAttemptCount < MAX_RETRY_ATTEMPTS) {
          Result.retry()
        } else {
          Result.failure()
        }
      }
    }
  }

  companion object {
    private const val TAG = "AutoBackupWorker"
    private const val MAX_RETRY_ATTEMPTS = 3
  }
}

object AutoBackupScheduler {
  const val UNIQUE_PERIODIC_WORK_NAME = "neko_auto_backup_periodic"
  const val UNIQUE_IMMEDIATE_WORK_NAME = "neko_auto_backup_now"

  fun schedulePeriodic(context: Context, frequencyHours: Int) {
    val clampedHours = frequencyHours.coerceAtLeast(1).toLong()
    val constraints = Constraints.Builder().setRequiresStorageNotLow(true).build()
    val request =
      PeriodicWorkRequestBuilder<AutoBackupWorker>(clampedHours, TimeUnit.HOURS)
        .setConstraints(constraints)
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
        .build()

    WorkManager.getInstance(context)
      .enqueueUniquePeriodicWork(
        UNIQUE_PERIODIC_WORK_NAME,
        ExistingPeriodicWorkPolicy.UPDATE,
        request,
      )
  }

  fun cancel(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
  }

  fun enqueueImmediate(context: Context) {
    val request = OneTimeWorkRequestBuilder<AutoBackupWorker>().build()
    WorkManager.getInstance(context)
      .enqueueUniqueWork(UNIQUE_IMMEDIATE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
  }

  suspend fun syncFromPreferences(context: Context) {
    runCatching {
      val prefs = context.dataStore.data.first()
      val enabled = prefs[AutoBackupEnabledKey] ?: false
      if (enabled) {
        val frequencyHours =
          prefs[AutoBackupFrequencyHoursKey] ?: AutoBackupFrequency.EVERY_24_HOURS.hours
        schedulePeriodic(context, frequencyHours)
      } else {
        cancel(context)
      }
    }.onFailure { e ->
      Timber.tag("AutoBackupScheduler").w(e, "Failed to sync auto-backup schedule")
    }
  }

  suspend fun getNextScheduledTimeMillis(context: Context): Long? =
    withContext(Dispatchers.IO) {
      runCatching {
          val infos =
            WorkManager.getInstance(context)
              .getWorkInfosForUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
              .get()
          val active =
            infos.firstOrNull {
              it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING
            }
          active?.nextScheduleTimeMillis?.takeIf { it > 0L && it != Long.MAX_VALUE }
        }
        .getOrNull()
    }
}
