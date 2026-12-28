package neko.music.app.ui.seasonal

import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Pure-Kotlin snowfall particle engine decoupled from Android View/Activity lifecycles.
 * Mutates pre-allocated [Snowflake] objects in-place for zero per-frame allocations.
 */
class SnowfallEngine(
  private val random: Random = Random.Default,
) {
  val particles: MutableList<Snowflake> = ArrayList(SnowfallConfig.DEFAULT_PARTICLE_COUNT)

  var elapsedSeconds: Float = 0f
    private set

  private var lastWidthPx: Float = 0f
  private var lastHeightPx: Float = 0f
  private var lastDensity: Float = 1f
  private var lastConfig: SnowfallConfig? = null

  fun syncDimensionsAndConfig(
    widthPx: Float,
    heightPx: Float,
    density: Float,
    rawConfig: SnowfallConfig,
  ) {
    if (widthPx <= 0f || heightPx <= 0f) return
    val safeDensity = density.coerceAtLeast(0.75f)
    val config = rawConfig.normalized()
    val targetCount = effectiveParticleCount(widthPx, heightPx, safeDensity, config)

    val sizeChanged =
      lastWidthPx > 0f &&
        lastHeightPx > 0f &&
        (lastWidthPx != widthPx || lastHeightPx != heightPx)

    if (sizeChanged && particles.isNotEmpty()) {
      val scaleX = widthPx / lastWidthPx
      val scaleY = heightPx / lastHeightPx
      for (i in 0 until particles.size) {
        val flake = particles[i]
        flake.x = (flake.x * scaleX).coerceIn(0f, widthPx)
        flake.y = (flake.y * scaleY).coerceIn(0f, heightPx)
      }
    }

    val radiusRangeChanged =
      lastConfig?.let {
        it.minParticleRadiusDp != config.minParticleRadiusDp ||
          it.maxParticleRadiusDp != config.maxParticleRadiusDp ||
          lastDensity != safeDensity
      } ?: false

    if (particles.isEmpty() || radiusRangeChanged) {
      particles.clear()
      for (i in 0 until targetCount) {
        val layer = layerForIndex(i, targetCount)
        particles.add(createSnowflake(widthPx, heightPx, safeDensity, config, layer, startAtTop = false))
      }
    } else if (particles.size < targetCount) {
      for (i in particles.size until targetCount) {
        val layer = layerForIndex(i, targetCount)
        particles.add(createSnowflake(widthPx, heightPx, safeDensity, config, layer, startAtTop = false))
      }
    } else if (particles.size > targetCount) {
      while (particles.size > targetCount) {
        particles.removeAt(particles.lastIndex)
      }
    }

    lastWidthPx = widthPx
    lastHeightPx = heightPx
    lastDensity = safeDensity
    lastConfig = config
  }

  fun step(
    dtSeconds: Float,
    widthPx: Float,
    heightPx: Float,
    rawConfig: SnowfallConfig,
    capsuleManager: CapsuleSnowManager? = null,
    density: Float = lastDensity,
  ) {
    if (widthPx <= 0f || heightPx <= 0f || particles.isEmpty()) return
    val clampedDt = dtSeconds.coerceIn(0f, MAX_FRAME_DELTA_SECONDS)
    if (clampedDt <= 0f) return

    elapsedSeconds += clampedDt
    val config = rawConfig.normalized()
    val hasCapsules = capsuleManager != null && capsuleManager.drifts.isNotEmpty()
    for (i in 0 until particles.size) {
      val flake = particles[i]
      flake.advance(
        dtSeconds = clampedDt,
        elapsedSeconds = elapsedSeconds,
        widthPx = widthPx,
        heightPx = heightPx,
        config = config,
        random = random,
      )
      if (hasCapsules && capsuleManager!!.tryAccumulateFlake(flake, density)) {
        // Respawn at top with gentle horizontal bias over active capsules so snow concentrates
        // naturally above the capsules without cluttering the rest of the bottom edge.
        flake.y = -flake.radiusPx - random.nextFloat() * 24f
        flake.x = pickRespawnX(widthPx, capsuleManager)
      }
    }
    capsuleManager?.step(clampedDt, density)
  }

  private fun pickRespawnX(widthPx: Float, capsuleManager: CapsuleSnowManager): Float {
    val drifts = capsuleManager.drifts
    if (drifts.isNotEmpty() && random.nextFloat() < CAPSULE_CONCENTRATION_RATIO) {
      val target = drifts.values.first()
      val span = (target.bounds.right - target.bounds.left).coerceAtLeast(1f)
      return (target.bounds.left + random.nextFloat() * span).coerceIn(0f, widthPx)
    }
    return random.nextFloat() * widthPx
  }

  fun reset() {
    particles.clear()
    elapsedSeconds = 0f
    lastWidthPx = 0f
    lastHeightPx = 0f
    lastConfig = null
  }

  internal fun effectiveParticleCount(
    widthPx: Float,
    heightPx: Float,
    density: Float,
    config: SnowfallConfig,
  ): Int {
    if (config.particleCount <= 0) return 0
    val widthDp = widthPx / density
    val heightDp = heightPx / density
    val areaDp = widthDp * heightDp
    val areaFactor = (areaDp / REFERENCE_SCREEN_AREA_DP2).coerceIn(0.65f, 1.35f)
    return (config.particleCount * areaFactor)
      .roundToInt()
      .coerceIn(MIN_ACTIVE_PARTICLES.coerceAtMost(config.particleCount), SnowfallConfig.MAX_PARTICLE_COUNT)
  }

  internal fun layerForIndex(index: Int, totalCount: Int): SnowflakeLayer {
    if (totalCount <= 0) return SnowflakeLayer.SMALL
    val smallEnd = (totalCount * SnowflakeLayer.SMALL.targetRatio).roundToInt()
    val mediumEnd = smallEnd + (totalCount * SnowflakeLayer.MEDIUM.targetRatio).roundToInt()
    return when {
      index < smallEnd -> SnowflakeLayer.SMALL
      index < mediumEnd -> SnowflakeLayer.MEDIUM
      else -> SnowflakeLayer.LARGE
    }
  }

  private fun createSnowflake(
    widthPx: Float,
    heightPx: Float,
    density: Float,
    config: SnowfallConfig,
    layer: SnowflakeLayer,
    startAtTop: Boolean,
  ): Snowflake {
    val minR = config.minParticleRadiusDp
    val maxR = config.maxParticleRadiusDp
    val span = (maxR - minR).coerceAtLeast(0.1f)

    val radiusDp: Float
    val speedDpPerSec: Float
    val opacityFactor: Float
    val oscAmpDp: Float
    val driftRangeDpPerSec: Float

    when (layer) {
      SnowflakeLayer.SMALL -> {
        radiusDp = minR + random.nextFloat() * (span * 0.32f)
        speedDpPerSec = lerp(24f, 42f, random.nextFloat())
        opacityFactor = lerp(0.42f, 0.65f, random.nextFloat())
        oscAmpDp = lerp(4f, 9f, random.nextFloat())
        driftRangeDpPerSec = lerp(-5f, 7f, random.nextFloat())
      }
      SnowflakeLayer.MEDIUM -> {
        radiusDp = minR + span * lerp(0.32f, 0.68f, random.nextFloat())
        speedDpPerSec = lerp(44f, 66f, random.nextFloat())
        opacityFactor = lerp(0.62f, 0.85f, random.nextFloat())
        oscAmpDp = lerp(7f, 13f, random.nextFloat())
        driftRangeDpPerSec = lerp(-8f, 11f, random.nextFloat())
      }
      SnowflakeLayer.LARGE -> {
        radiusDp = minR + span * lerp(0.68f, 1.0f, random.nextFloat())
        speedDpPerSec = lerp(68f, 94f, random.nextFloat())
        opacityFactor = lerp(0.78f, 1.0f, random.nextFloat())
        oscAmpDp = lerp(10f, 16f, random.nextFloat())
        driftRangeDpPerSec = lerp(-10f, 14f, random.nextFloat())
      }
    }

    val radiusPx = radiusDp * density
    val startY =
      if (startAtTop) -radiusPx - random.nextFloat() * 24f
      else random.nextFloat() * heightPx

    return Snowflake(
      x = random.nextFloat() * widthPx,
      y = startY,
      radiusPx = radiusPx,
      baseSpeedPxPerSec = speedDpPerSec * density,
      driftPxPerSec = driftRangeDpPerSec * density,
      oscillationAmplitudePx = oscAmpDp * density,
      oscillationFrequencyRadPerSec = lerp(0.55f, 1.45f, random.nextFloat()),
      oscillationPhaseRad = random.nextFloat() * (Math.PI.toFloat() * 2f),
      opacity = opacityFactor.coerceIn(0.05f, 1f),
      colorRgb = COOL_SNOW_PALETTE[random.nextInt(COOL_SNOW_PALETTE.size)],
      layer = layer,
    )
  }

  private fun lerp(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction

  companion object {
    private const val REFERENCE_SCREEN_AREA_DP2 = 390f * 844f
    private const val MIN_ACTIVE_PARTICLES = 24
    private const val CAPSULE_CONCENTRATION_RATIO = 0.42f
    internal const val MAX_FRAME_DELTA_SECONDS = 0.05f

    private val COOL_SNOW_PALETTE =
      intArrayOf(
        0xFFFFFF, // Pure soft white
        0xF5F9FF, // Cool alabaster white
        0xEBF3FF, // Soft glacier tint
        0xE3EEFF, // Subtle ice blue tint
      )
  }
}
