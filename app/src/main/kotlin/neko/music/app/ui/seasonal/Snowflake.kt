package neko.music.app.ui.seasonal

import kotlin.math.cos
import kotlin.random.Random

/**
 * Mutable per-particle state reused across animation frames to avoid heap allocations.
 */
class Snowflake(
  var x: Float,
  var y: Float,
  var radiusPx: Float,
  var baseSpeedPxPerSec: Float,
  var driftPxPerSec: Float,
  var oscillationAmplitudePx: Float,
  var oscillationFrequencyRadPerSec: Float,
  var oscillationPhaseRad: Float,
  var opacity: Float,
  var colorRgb: Int,
  var layer: SnowflakeLayer,
) {
  fun advance(
    dtSeconds: Float,
    elapsedSeconds: Float,
    widthPx: Float,
    heightPx: Float,
    config: SnowfallConfig,
    random: Random,
  ) {
    if (widthPx <= 0f || heightPx <= 0f || dtSeconds <= 0f) return

    y += baseSpeedPxPerSec * config.fallingSpeedMultiplier * dtSeconds

    // Derivative of A * sin(w * t + phase) gives smooth incremental oscillation velocity
    // without allocating or drifting away from the particle's wrapped base trajectory.
    val swayVelocityPxPerSec =
      cos(elapsedSeconds * oscillationFrequencyRadPerSec + oscillationPhaseRad) *
        oscillationAmplitudePx *
        oscillationFrequencyRadPerSec
    x += (driftPxPerSec + swayVelocityPxPerSec) * config.horizontalDriftIntensity * dtSeconds

    if (y - radiusPx > heightPx) {
      y = -radiusPx - random.nextFloat() * (radiusPx * 4f + 16f)
      x = random.nextFloat() * widthPx
    }

    val minX = -radiusPx
    val maxX = widthPx + radiusPx
    if (x < minX) {
      x = maxX - (minX - x) % (widthPx + radiusPx * 2f)
    } else if (x > maxX) {
      x = minX + (x - maxX) % (widthPx + radiusPx * 2f)
    }
  }
}
