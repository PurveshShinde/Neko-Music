package neko.music.app.ui.seasonal.newyear.animation

enum class FireworkPattern(val weight: Float) {
  CHRYSANTHEMUM(0.25f),
  PEONY(0.23f),
  WILLOW(0.20f),
  RING(0.15f),
  MIXED_BURST(0.17f),
}

/**
 * Ascending firework mortar rocket that leaves a warm glowing wake before detonating cleanly at
 * its target sky coordinates.
 */
class FireworkRocket {
  var active: Boolean = false
  var startX: Float = 0f
  var startY: Float = 0f
  var targetX: Float = 0f
  var targetY: Float = 0f
  var currentX: Float = 0f
  var currentY: Float = 0f
  var prevX: Float = 0f
  var prevY: Float = 0f
  var elapsedSec: Float = 0f
  var flightDurationSec: Float = 0.48f
  var colorArgb: Int = 0xFFE8C872.toInt()
}

/**
 * Pre-allocated particle slot storing trajectory, gravity, fade lifetime, and time-sampled circular
 * trail history so trails stay lush and smooth across 60Hz and 120Hz displays.
 */
class FireworkParticle {
  var active: Boolean = false
  var x: Float = 0f
  var y: Float = 0f
  var vx: Float = 0f
  var vy: Float = 0f
  var gravityPxPerSec2: Float = 140f
  var dragPerSec: Float = 1.15f
  var ageSec: Float = 0f
  var maxLifeSec: Float = 1.7f
  var opacity: Float = 1f
  var baseRadiusPx: Float = 2.6f
  var colorArgb: Int = 0xFFE8C872.toInt()
  var isWillowSpark: Boolean = false
  var twinklePhase: Float = 0f
  var trailSampleTimerSec: Float = 0f

  val trailX: FloatArray = FloatArray(MAX_TRAIL_HISTORY)
  val trailY: FloatArray = FloatArray(MAX_TRAIL_HISTORY)
  var trailCount: Int = 0
  var trailHead: Int = 0
  var trailLimit: Int = 12

  fun resetTrail(startX: Float, startY: Float, limit: Int) {
    trailLimit = limit.coerceIn(2, MAX_TRAIL_HISTORY)
    trailHead = 0
    trailCount = 1
    trailSampleTimerSec = 0f
    trailX[0] = startX
    trailY[0] = startY
  }

  fun pushTrailPoint(px: Float, py: Float) {
    trailHead = (trailHead + 1) % trailLimit
    trailX[trailHead] = px
    trailY[trailHead] = py
    if (trailCount < trailLimit) {
      trailCount++
    }
  }

  companion object {
    const val MAX_TRAIL_HISTORY = 22
  }
}

/**
 * Metadata for an active firework burst (used for initial flash glow & spatial spacing checks).
 */
class FireworkBurstState {
  var active: Boolean = false
  var originX: Float = 0f
  var originY: Float = 0f
  var ageSec: Float = 0f
  var maxAgeSec: Float = 1.8f
  var primaryColorArgb: Int = 0xFFE8C872.toInt()
  var pattern: FireworkPattern = FireworkPattern.CHRYSANTHEMUM
}
