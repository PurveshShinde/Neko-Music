package neko.music.app.ui.seasonal.newyear

import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import neko.music.app.BuildConfig

enum class NewYearPreviewMode {
  FULL,
  FIREWORKS_ONLY,
  SNOWFALL_ONLY,
}

data class CountdownSnapshot(
  val days: Int,
  val hours: Int,
  val minutes: Int,
  val seconds: Int,
  val totalRemainingMillis: Long,
) {
  val isZero: Boolean
    get() = totalRemainingMillis <= 0L

  companion object {
    val ZERO = CountdownSnapshot(days = 0, hours = 0, minutes = 0, seconds = 0, totalRemainingMillis = 0L)
  }
}

data class NewYearFireworkPaletteConfig(
  val colorsArgb: IntArray =
    intArrayOf(
      0xFFE8C872.toInt(), // Champagne gold
      0xFFFDF8EE.toInt(), // Warm cream white
      0xFF8CD3FF.toInt(), // Ice blue
      0xFFF3B178.toInt(), // Warm amber gold
      0xFFD8E4F0.toInt(), // Moonlit silver
      0xFFE9969A.toInt(), // Subtle rose champagne
    ),
)

data class NewYearConfig(
  val targetYear: Int = DEFAULT_TARGET_YEAR,
  val expirationDateExclusive: LocalDate = LocalDate.of(DEFAULT_TARGET_YEAR, Month.JANUARY, 2),
  val burstParticleCount: Int = 60,
  val baselineInitialSpeedDpPerSec: Float = 290f,
  val gravityRangeDpPerSec2: ClosedFloatingPointRange<Float> = 120f..178f,
  val particleLifetimeRangeSec: ClosedFloatingPointRange<Float> = 1.35f..2.15f,
  val trailLengthRange: IntRange = 10..18,
  val burstIntervalRangeSec: ClosedFloatingPointRange<Float> = 0.35f..0.95f,
  val maxSimultaneousBursts: Int = 8,
  val snowfallMaxParticles: Int = 46,
) {
  fun targetInstant(zoneId: ZoneId): java.time.Instant =
    ZonedDateTime.of(targetYear, 1, 1, 0, 0, 0, 0, zoneId).toInstant()

  fun expirationInstant(zoneId: ZoneId): java.time.Instant =
    expirationDateExclusive.atStartOfDay(zoneId).toInstant()

  companion object {
    const val DEFAULT_TARGET_YEAR = 2027
    const val ONE_MINUTE_MILLIS = 60L * 1000L
    const val FIVE_MINUTES_MILLIS = 5L * 60L * 1000L
  }
}

/**
 * Debug-only target override for testing live wall-clock midnight transitions (defaulting to a
 * live 1-minute countdown on debug builds when active) without touching production targets.
 */
data class NewYearDebugOverride(
  val customTargetEpochMillis: Long? = null,
  val previewMode: NewYearPreviewMode = NewYearPreviewMode.FULL,
  val forceShowCelebration: Boolean = false,
  val particleDensityMultiplier: Float = 1.0f,
  val seededRandomSeed: Long? = null,
) {
  val isDebugBuild: Boolean
    get() = BuildConfig.DEBUG
}
