package neko.music.app.ui.seasonal.newyear.animation

import kotlin.math.PI
import kotlin.random.Random
import neko.music.app.ui.seasonal.SnowfallConfig
import neko.music.app.ui.seasonal.Snowflake
import neko.music.app.ui.seasonal.SnowflakeLayer

/**
 * Independent decorative snowfall engine for the New Year countdown card and Midnight celebration.
 * Reuses the existing [Snowflake] particle model while keeping its configuration and lifecycle
 * completely separate from [neko.music.app.constants.SeasonalSnowfallEnabledKey].
 */
class NewYearSnowfallEngine(
  private val maxParticles: Int = 46,
  private val random: Random = Random.Default,
) {
  val particles: MutableList<Snowflake> = ArrayList(maxParticles)
  private var elapsedSeconds: Float = 0f
  private var lastW: Float = 0f
  private var lastH: Float = 0f

  private val snowConfig =
    SnowfallConfig(
      enabled = true,
      particleCount = maxParticles,
      fallingSpeedMultiplier = 0.85f,
      horizontalDriftIntensity = 0.80f,
      particleOpacity = 0.78f,
    )

  fun syncDimensions(widthPx: Float, heightPx: Float, density: Float, countOverride: Int = maxParticles) {
    if (widthPx <= 0f || heightPx <= 0f) return
    val safeDensity = density.coerceAtLeast(0.75f)
    val targetCount = countOverride.coerceIn(0, maxParticles)

    if (lastW > 0f && lastH > 0f && (lastW != widthPx || lastH != heightPx) && particles.isNotEmpty()) {
      val sx = widthPx / lastW
      val sy = heightPx / lastH
      for (i in 0 until particles.size) {
        particles[i].x = (particles[i].x * sx).coerceIn(0f, widthPx)
        particles[i].y = (particles[i].y * sy).coerceIn(0f, heightPx)
      }
    }

    while (particles.size < targetCount) {
      particles.add(createParticle(widthPx, heightPx, safeDensity, particles.size, targetCount))
    }
    while (particles.size > targetCount) {
      particles.removeAt(particles.lastIndex)
    }

    lastW = widthPx
    lastH = heightPx
  }

  fun step(dtSeconds: Float, widthPx: Float, heightPx: Float, density: Float, countOverride: Int = maxParticles) {
    if (widthPx <= 0f || heightPx <= 0f || dtSeconds <= 0f) return
    syncDimensions(widthPx, heightPx, density, countOverride)
    val dt = dtSeconds.coerceIn(0f, 0.05f)
    elapsedSeconds += dt
    for (i in 0 until particles.size) {
      particles[i].advance(
        dtSeconds = dt,
        elapsedSeconds = elapsedSeconds,
        widthPx = widthPx,
        heightPx = heightPx,
        config = snowConfig,
        random = random,
      )
    }
  }

  fun reset() {
    particles.clear()
    elapsedSeconds = 0f
    lastW = 0f
    lastH = 0f
  }

  private fun createParticle(
    widthPx: Float,
    heightPx: Float,
    density: Float,
    index: Int,
    totalCount: Int,
  ): Snowflake {
    val norm = index.toFloat() / totalCount.coerceAtLeast(1).toFloat()
    val layer =
      when {
        norm < 0.55f -> SnowflakeLayer.SMALL
        norm < 0.85f -> SnowflakeLayer.MEDIUM
        else -> SnowflakeLayer.LARGE
      }
    val radiusDp =
      when (layer) {
        SnowflakeLayer.SMALL -> 1.0f + random.nextFloat() * 0.7f
        SnowflakeLayer.MEDIUM -> 1.8f + random.nextFloat() * 0.8f
        SnowflakeLayer.LARGE -> 2.7f + random.nextFloat() * 0.9f
      }
    val speedDp =
      when (layer) {
        SnowflakeLayer.SMALL -> 18f + random.nextFloat() * 14f
        SnowflakeLayer.MEDIUM -> 30f + random.nextFloat() * 16f
        SnowflakeLayer.LARGE -> 44f + random.nextFloat() * 18f
      }
    // ~18% subtle champagne-gold glinting flakes mixed into soft warm/cool white snow.
    val color =
      if (random.nextFloat() < 0.18f) {
        0xFFE8C872.toInt()
      } else if (random.nextBoolean()) {
        0xFFFDF8EE.toInt()
      } else {
        0xFFD8ECFF.toInt()
      }
    val opacity =
      when (layer) {
        SnowflakeLayer.SMALL -> 0.35f + random.nextFloat() * 0.25f
        SnowflakeLayer.MEDIUM -> 0.55f + random.nextFloat() * 0.25f
        SnowflakeLayer.LARGE -> 0.72f + random.nextFloat() * 0.22f
      }

    return Snowflake(
      x = random.nextFloat() * widthPx,
      y = random.nextFloat() * heightPx,
      radiusPx = radiusDp * density,
      baseSpeedPxPerSec = speedDp * density,
      driftPxPerSec = (random.nextFloat() - 0.5f) * 14f * density,
      oscillationAmplitudePx = (4f + random.nextFloat() * 8f) * density,
      oscillationFrequencyRadPerSec = 0.7f + random.nextFloat() * 1.1f,
      oscillationPhaseRad = random.nextFloat() * (2f * PI).toFloat(),
      opacity = opacity,
      colorRgb = color and 0x00FFFFFF,
      layer = layer,
    )
  }
}
