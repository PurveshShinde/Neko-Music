package neko.music.app.ui.seasonal.newyear

import androidx.compose.runtime.Stable
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import neko.music.app.BuildConfig

enum class NewYearPhase {
  EXPIRED,
  COUNTDOWN,
  CELEBRATING,
}

data class NewYearUiState(
  val phase: NewYearPhase = NewYearPhase.EXPIRED,
  val countdown: CountdownSnapshot = CountdownSnapshot.ZERO,
  val celebratedYear: Int = 0,
  val isScreenActive: Boolean = false,
  val previewMode: NewYearPreviewMode = NewYearPreviewMode.FULL,
  val particleDensityMultiplier: Float = 1.0f,
  val isUsingDebugTimer: Boolean = false,
  val seededRandomSeed: Long? = null,
) {
  val showCountdownCard: Boolean
    get() = phase == NewYearPhase.COUNTDOWN

  val showCelebrationOverlay: Boolean
    get() = phase == NewYearPhase.CELEBRATING

  val isNewYearSnowActive: Boolean
    get() = phase == NewYearPhase.COUNTDOWN || phase == NewYearPhase.CELEBRATING
}

/**
 * Central lifecycle-safe controller coordinating the New Year 2027 countdown, once-only midnight
 * celebration transition, clock/timezone recalculation, and debug-only 5-minute/custom timers.
 */
@Stable
class NewYearCelebrationController(
  val config: NewYearConfig = NewYearConfig(),
  private val clock: NewYearClock = NewYearClock(config),
  private val isDebugMode: Boolean = BuildConfig.DEBUG,
  private val onPersistCelebratedYear: (Int) -> Unit = {},
  private val onPersistDebugTarget: ((Long?) -> Unit)? = null,
) {
  private val _state = MutableStateFlow(NewYearUiState())
  val state: StateFlow<NewYearUiState> = _state.asStateFlow()

  private var celebratedYear: Int = 0
  private var debugTargetEpochMillis: Long? = null
  private var debugPreviewMode: NewYearPreviewMode = NewYearPreviewMode.FULL
  private var forceDebugCelebration: Boolean = false
  private var hasActivatedCelebrationOnce: Boolean = false
  private var debugTimerInitialized: Boolean = false

  private var clearedStaleDebugLockout: Boolean = false

  /**
   * Called once debug preferences or initial app state is ready. In debug builds only, starts with
   * a real-time 1-minute wall-clock countdown so midnight activation can be verified live.
   */
  fun initializeDebugDefaultFiveMinuteClockIfNeeded(
    persistedDebugTargetMillis: Long? = null,
    onSaveDebugTarget: ((Long?) -> Unit)? = null,
  ) {
    if (!isDebugMode) return
    val saveCallback = onSaveDebugTarget ?: onPersistDebugTarget
    val nowMs = clock.nowInstant().toEpochMilli()
    if (persistedDebugTargetMillis != null && persistedDebugTargetMillis > 0L && (!clearedStaleDebugLockout || persistedDebugTargetMillis > nowMs)) {
      val cappedTarget = minOf(persistedDebugTargetMillis, nowMs + NewYearConfig.ONE_MINUTE_MILLIS)
      debugTargetEpochMillis = cappedTarget
      debugTimerInitialized = true
      if (cappedTarget != persistedDebugTargetMillis) {
        saveCallback?.invoke(cappedTarget)
      }
    } else if (!debugTimerInitialized && debugTargetEpochMillis == null || (clearedStaleDebugLockout && (persistedDebugTargetMillis ?: 0L) <= nowMs)) {
      val target = nowMs + NewYearConfig.ONE_MINUTE_MILLIS
      debugTargetEpochMillis = target
      debugTimerInitialized = true
      saveCallback?.invoke(target)
    }
    refreshFromClock()
  }

  fun setCelebratedYear(year: Int) {
    if (isDebugMode && (debugTargetEpochMillis != null || forceDebugCelebration)) {
      if (year >= config.targetYear) {
        // Active debug test timer stays replayable without locking out testing.
        clearedStaleDebugLockout = true
        celebratedYear = 0
        hasActivatedCelebrationOnce = false
        forceDebugCelebration = false
        onPersistCelebratedYear(0)
        val nowMs = clock.nowInstant().toEpochMilli()
        val activeTarget = debugTargetEpochMillis
        if (activeTarget != null && activeTarget <= nowMs) {
          val nextTarget = nowMs + NewYearConfig.ONE_MINUTE_MILLIS
          debugTargetEpochMillis = nextTarget
          onPersistDebugTarget?.invoke(nextTarget)
        }
      }
      refreshFromClock()
      return
    }
    celebratedYear = year
    if (year >= config.targetYear) {
      hasActivatedCelebrationOnce = true
      forceDebugCelebration = false
    }
    refreshFromClock()
  }

  fun setScreenActive(active: Boolean) {
    _state.update { it.copy(isScreenActive = active) }
    if (active) {
      refreshFromClock()
    }
  }

  /**
   * Recalculates remaining time and phase strictly from current wall-clock time & local timezone.
   * Thread-safe and idempotent against duplicate resume/timer ticks.
   */
  fun refreshFromClock(now: Instant = clock.nowInstant()) {
    val activeDebugTarget = if (isDebugMode) debugTargetEpochMillis else null

    if (isDebugMode && forceDebugCelebration) {
      _state.update {
        it.copy(
          phase = NewYearPhase.CELEBRATING,
          countdown = CountdownSnapshot.ZERO,
          celebratedYear = celebratedYear,
          previewMode = debugPreviewMode,
          isUsingDebugTimer = true,
        )
      }
      return
    }

    if (clock.isExpired(now, activeDebugTarget)) {
      _state.update {
        it.copy(
          phase = NewYearPhase.EXPIRED,
          countdown = CountdownSnapshot.ZERO,
          celebratedYear = celebratedYear,
          isUsingDebugTimer = false,
        )
      }
      return
    }

    val snapshot = clock.calculateCountdown(now, activeDebugTarget)
    val shouldTrigger =
      clock.shouldTriggerCelebration(
        celebratedYear = celebratedYear,
        now = now,
        debugTargetEpochMillis = activeDebugTarget,
      )

    if (shouldTrigger) {
      hasActivatedCelebrationOnce = true
      _state.update {
        it.copy(
          phase = NewYearPhase.CELEBRATING,
          countdown = CountdownSnapshot.ZERO,
          celebratedYear = celebratedYear,
          previewMode = if (isDebugMode) debugPreviewMode else NewYearPreviewMode.FULL,
          isUsingDebugTimer = activeDebugTarget != null,
        )
      }
      return
    }

    if (hasActivatedCelebrationOnce && celebratedYear < config.targetYear && snapshot.isZero) {
      // Keep celebration overlay up until the user explicitly dismisses it.
      return
    }

    val nextPhase =
      if (clock.shouldShowCountdownCard(celebratedYear, now, activeDebugTarget)) {
        NewYearPhase.COUNTDOWN
      } else {
        NewYearPhase.EXPIRED
      }

    _state.update {
      it.copy(
        phase = nextPhase,
        countdown = snapshot,
        celebratedYear = celebratedYear,
        previewMode = if (isDebugMode) debugPreviewMode else NewYearPreviewMode.FULL,
        isUsingDebugTimer = activeDebugTarget != null,
      )
    }
  }

  /**
   * Completes celebration display:
   * - Real target (`debugTargetEpochMillis == null && !forceDebugCelebration`, or `!isDebugMode`):
   *   strictly persists [NewYearConfig.targetYear] so it only plays once.
   * - Explicit debug test timer (`isDebugMode && (debugTargetEpochMillis != null || forceDebugCelebration)`):
   *   arms a fresh 1-minute countdown so test runs remain repeatable.
   */
  fun dismissCelebration(onSaveDebugTarget: ((Long?) -> Unit)? = null) {
    val isExplicitDebugOverride = isDebugMode && (debugTargetEpochMillis != null || forceDebugCelebration)
    if (isExplicitDebugOverride) {
      val saveCallback = onSaveDebugTarget ?: onPersistDebugTarget
      forceDebugCelebration = false
      hasActivatedCelebrationOnce = false
      celebratedYear = 0
      onPersistCelebratedYear(0)
      val nowMs = clock.nowInstant().toEpochMilli()
      if (debugTargetEpochMillis == null || debugTargetEpochMillis!! <= nowMs) {
        val nextTarget = nowMs + NewYearConfig.ONE_MINUTE_MILLIS
        debugTargetEpochMillis = nextTarget
        saveCallback?.invoke(nextTarget)
      }
      refreshFromClock()
      return
    }
    forceDebugCelebration = false
    hasActivatedCelebrationOnce = true
    celebratedYear = config.targetYear
    onPersistCelebratedYear(config.targetYear)
    refreshFromClock()
  }

  // --- Debug-only test controls (no-ops in release builds) ---

  fun startDebugCountdownSeconds(secondsFromNow: Long, onSaveDebugTarget: ((Long?) -> Unit)? = null) {
    if (!isDebugMode) return
    val target = clock.nowInstant().toEpochMilli() + secondsFromNow.coerceAtLeast(1L) * 1000L
    debugTargetEpochMillis = target
    debugPreviewMode = NewYearPreviewMode.FULL
    forceDebugCelebration = false
    hasActivatedCelebrationOnce = false
    celebratedYear = 0
    onPersistCelebratedYear(0)
    onSaveDebugTarget?.invoke(target)
    refreshFromClock()
  }

  fun triggerDebugCelebration(mode: NewYearPreviewMode = NewYearPreviewMode.FULL) {
    if (!isDebugMode) return
    debugPreviewMode = mode
    forceDebugCelebration = true
    hasActivatedCelebrationOnce = true
    refreshFromClock()
  }

  fun useRealMidnightTarget(onSaveDebugTarget: ((Long?) -> Unit)? = null) {
    if (!isDebugMode) return
    debugTargetEpochMillis = null
    debugPreviewMode = NewYearPreviewMode.FULL
    forceDebugCelebration = false
    debugTimerInitialized = true
    onSaveDebugTarget?.invoke(null)
    refreshFromClock()
  }

  fun resetCelebrationForTesting(onSaveDebugTarget: ((Long?) -> Unit)? = null) {
    if (!isDebugMode) return
    celebratedYear = 0
    hasActivatedCelebrationOnce = false
    forceDebugCelebration = false
    debugPreviewMode = NewYearPreviewMode.FULL
    onPersistCelebratedYear(0)
    startDebugCountdownSeconds(60L, onSaveDebugTarget)
  }

  fun setDebugDensityMultiplier(multiplier: Float) {
    if (!isDebugMode) return
    _state.update { it.copy(particleDensityMultiplier = multiplier.coerceIn(0.25f, 2.0f)) }
  }

  fun setDebugRandomSeed(seed: Long?) {
    if (!isDebugMode) return
    _state.update { it.copy(seededRandomSeed = seed) }
  }
}
