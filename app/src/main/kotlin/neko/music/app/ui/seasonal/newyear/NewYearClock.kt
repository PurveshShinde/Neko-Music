package neko.music.app.ui.seasonal.newyear

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * Wall-clock & timezone-safe calculator using `java.time`.
 * Countdown values are always recomputed from current wall time vs target timestamp so backgrounding,
 * process kills, clock changes, and timezone switches remain 100% accurate.
 */
class NewYearClock(
  private val config: NewYearConfig = NewYearConfig(),
  private val systemClockProvider: () -> Clock = { Clock.systemDefaultZone() },
) {
  fun nowInstant(): Instant = systemClockProvider().instant()

  fun zoneId(): ZoneId = systemClockProvider().zone

  fun effectiveTargetInstant(debugTargetEpochMillis: Long?): Instant =
    if (debugTargetEpochMillis != null) {
      Instant.ofEpochMilli(debugTargetEpochMillis)
    } else {
      config.targetInstant(zoneId())
    }

  fun calculateCountdown(
    now: Instant = nowInstant(),
    debugTargetEpochMillis: Long? = null,
  ): CountdownSnapshot {
    val target = effectiveTargetInstant(debugTargetEpochMillis)
    val remainingMillis = (target.toEpochMilli() - now.toEpochMilli()).coerceAtLeast(0L)
    if (remainingMillis == 0L) return CountdownSnapshot.ZERO

    val totalSeconds = (remainingMillis + 999L) / 1000L
    val days = (totalSeconds / 86_400L).toInt()
    val hours = ((totalSeconds % 86_400L) / 3_600L).toInt()
    val minutes = ((totalSeconds % 3_600L) / 60L).toInt()
    val seconds = (totalSeconds % 60L).toInt()
    return CountdownSnapshot(
      days = days,
      hours = hours,
      minutes = minutes,
      seconds = seconds,
      totalRemainingMillis = remainingMillis,
    )
  }

  fun isExpired(now: Instant = nowInstant(), debugTargetEpochMillis: Long? = null): Boolean {
    // Active debug test clocks should never appear pre-expired before testing completes.
    if (debugTargetEpochMillis != null) return false
    return !now.isBefore(config.expirationInstant(zoneId()))
  }

  fun shouldShowCountdownCard(
    celebratedYear: Int,
    now: Instant = nowInstant(),
    debugTargetEpochMillis: Long? = null,
  ): Boolean {
    if (isExpired(now, debugTargetEpochMillis)) return false
    val countdown = calculateCountdown(now, debugTargetEpochMillis)
    if (countdown.isZero && celebratedYear >= config.targetYear) return false
    return !countdown.isZero
  }

  fun shouldTriggerCelebration(
    celebratedYear: Int,
    now: Instant = nowInstant(),
    debugTargetEpochMillis: Long? = null,
  ): Boolean {
    if (isExpired(now, debugTargetEpochMillis)) return false
    if (celebratedYear >= config.targetYear) return false
    return calculateCountdown(now, debugTargetEpochMillis).isZero
  }
}
