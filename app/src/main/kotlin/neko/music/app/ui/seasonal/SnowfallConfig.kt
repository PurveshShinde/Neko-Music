package neko.music.app.ui.seasonal

enum class SnowflakeLayer(val targetRatio: Float) {
  SMALL(0.55f),
  MEDIUM(0.30f),
  LARGE(0.15f),
}

/**
 * Configuration for the reusable seasonal snowfall overlay.
 * Independent of date/event triggers so callers or future seasonal managers can supply rules.
 */
data class SnowfallConfig(
  val enabled: Boolean = false,
  val particleCount: Int = DEFAULT_PARTICLE_COUNT,
  val fallingSpeedMultiplier: Float = 1.0f,
  val horizontalDriftIntensity: Float = 1.0f,
  val particleOpacity: Float = 0.72f,
  val minParticleRadiusDp: Float = 1.2f,
  val maxParticleRadiusDp: Float = 3.8f,
) {
  fun normalized(): SnowfallConfig {
    val safeMin = minParticleRadiusDp.coerceIn(0.5f, 8.0f)
    val safeMax = maxParticleRadiusDp.coerceIn(safeMin, 12.0f)
    return copy(
      particleCount = particleCount.coerceIn(0, MAX_PARTICLE_COUNT),
      fallingSpeedMultiplier = fallingSpeedMultiplier.coerceIn(0.1f, 4.0f),
      horizontalDriftIntensity = horizontalDriftIntensity.coerceIn(0.0f, 3.0f),
      particleOpacity = particleOpacity.coerceIn(0.05f, 1.0f),
      minParticleRadiusDp = safeMin,
      maxParticleRadiusDp = safeMax,
    )
  }

  companion object {
    const val DEFAULT_PARTICLE_COUNT = 78
    const val MAX_PARTICLE_COUNT = 160
  }
}
