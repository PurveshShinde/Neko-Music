package neko.music.app.ui.seasonal.companion

import neko.music.app.constants.CatCompanionVariant

/**
 * Behavioral and timing profile defining a companion's individual temperament while sharing one
 * procedural skeletal rig and state machine.
 */
data class CatPersonalityProfile(
  val variant: CatCompanionVariant,
  val idleCooldownMinSec: Float,
  val idleCooldownMaxSec: Float,
  val patrolWeight: Float,
  val sitWeight: Float,
  val pawCleanWeight: Float,
  val headTiltWeight: Float,
  val lookAroundWeight: Float,
  val sniffWeight: Float,
  val yawnWeight: Float,
  val stretchWeight: Float,
  val playfulHopWeight: Float,
  val sleepChanceAfterSit: Float,
  val sleepTimeoutSec: Float,
  val sitDurationSec: Float,
  val blinkMinSec: Float,
  val blinkMaxSec: Float,
  val blinkDurationSec: Float,
  val tailSpeedScale: Float,
  val tailAmpScale: Float,
  val tailLiftOffset: Float,
  val headMotionScale: Float,
  val earAlertness: Float,
  val tracksSnowflakesClosely: Boolean,
  val flakePlayChance: Float,
  val approachSpeedScale: Float,
  val inspectDurationSec: Float,
  val windupDurationSec: Float,
  val innocentDurationSec: Float,
)

object CatPersonalityCatalog {

  val ORANGE_TABBY =
    CatPersonalityProfile(
      variant = CatCompanionVariant.ORANGE_TABBY,
      idleCooldownMinSec = 2.8f,
      idleCooldownMaxSec = 5.8f,
      patrolWeight = 0.14f,
      sitWeight = 0.10f,
      pawCleanWeight = 0.10f,
      headTiltWeight = 0.16f,
      lookAroundWeight = 0.24f,
      sniffWeight = 0.10f,
      yawnWeight = 0.02f,
      stretchWeight = 0.04f,
      playfulHopWeight = 0.10f,
      sleepChanceAfterSit = 0.12f,
      sleepTimeoutSec = 36f,
      sitDurationSec = 3.2f,
      blinkMinSec = 2.2f,
      blinkMaxSec = 3.8f,
      blinkDurationSec = 0.13f,
      tailSpeedScale = 1.32f,
      tailAmpScale = 1.28f,
      tailLiftOffset = 0.20f,
      headMotionScale = 1.15f,
      earAlertness = 1.2f,
      tracksSnowflakesClosely = true,
      flakePlayChance = 0.65f,
      approachSpeedScale = 1.15f,
      inspectDurationSec = 0.85f,
      windupDurationSec = 0.34f,
      innocentDurationSec = 2.15f,
    )

  val LUNA =
    CatPersonalityProfile(
      variant = CatCompanionVariant.WHITE_FLUFFY,
      idleCooldownMinSec = 4.6f,
      idleCooldownMaxSec = 8.8f,
      patrolWeight = 0.06f,
      sitWeight = 0.30f,
      pawCleanWeight = 0.22f,
      headTiltWeight = 0.22f,
      lookAroundWeight = 0.12f,
      sniffWeight = 0.04f,
      yawnWeight = 0.02f,
      stretchWeight = 0.02f,
      playfulHopWeight = 0.0f,
      sleepChanceAfterSit = 0.28f,
      sleepTimeoutSec = 24f,
      sitDurationSec = 6.2f,
      blinkMinSec = 3.0f,
      blinkMaxSec = 5.4f,
      blinkDurationSec = 0.21f,
      tailSpeedScale = 0.68f,
      tailAmpScale = 0.86f,
      tailLiftOffset = 0.04f,
      headMotionScale = 0.88f,
      earAlertness = 0.90f,
      tracksSnowflakesClosely = false,
      flakePlayChance = 0.18f,
      approachSpeedScale = 0.88f,
      inspectDurationSec = 1.22f,
      windupDurationSec = 0.48f,
      innocentDurationSec = 2.40f,
    )

  val BLACK_TUXEDO =
    CatPersonalityProfile(
      variant = CatCompanionVariant.BLACK_TUXEDO,
      idleCooldownMinSec = 3.4f,
      idleCooldownMaxSec = 6.6f,
      patrolWeight = 0.10f,
      sitWeight = 0.10f,
      pawCleanWeight = 0.10f,
      headTiltWeight = 0.30f,
      lookAroundWeight = 0.24f,
      sniffWeight = 0.14f,
      yawnWeight = 0.01f,
      stretchWeight = 0.01f,
      playfulHopWeight = 0.0f,
      sleepChanceAfterSit = 0.14f,
      sleepTimeoutSec = 34f,
      sitDurationSec = 4.2f,
      blinkMinSec = 2.8f,
      blinkMaxSec = 4.6f,
      blinkDurationSec = 0.14f,
      tailSpeedScale = 0.95f,
      tailAmpScale = 0.90f,
      tailLiftOffset = 0.12f,
      headMotionScale = 1.08f,
      earAlertness = 1.40f,
      tracksSnowflakesClosely = true,
      flakePlayChance = 0.25f,
      approachSpeedScale = 1.05f,
      inspectDurationSec = 1.58f,
      windupDurationSec = 0.44f,
      innocentDurationSec = 2.0f,
    )

  val GREY_CAT =
    CatPersonalityProfile(
      variant = CatCompanionVariant.GREY_CAT,
      idleCooldownMinSec = 5.4f,
      idleCooldownMaxSec = 10.2f,
      patrolWeight = 0.05f,
      sitWeight = 0.28f,
      pawCleanWeight = 0.16f,
      headTiltWeight = 0.08f,
      lookAroundWeight = 0.08f,
      sniffWeight = 0.03f,
      yawnWeight = 0.16f,
      stretchWeight = 0.13f,
      playfulHopWeight = 0.03f,
      sleepChanceAfterSit = 0.44f,
      sleepTimeoutSec = 18f,
      sitDurationSec = 7.4f,
      blinkMinSec = 3.2f,
      blinkMaxSec = 5.8f,
      blinkDurationSec = 0.23f,
      tailSpeedScale = 0.58f,
      tailAmpScale = 0.72f,
      tailLiftOffset = -0.05f,
      headMotionScale = 0.80f,
      earAlertness = 0.82f,
      tracksSnowflakesClosely = false,
      flakePlayChance = 0.12f,
      approachSpeedScale = 0.82f,
      inspectDurationSec = 1.38f,
      windupDurationSec = 0.50f,
      innocentDurationSec = 2.30f,
    )

  fun forVariant(variant: CatCompanionVariant): CatPersonalityProfile =
    when (variant) {
      CatCompanionVariant.ORANGE_TABBY -> ORANGE_TABBY
      CatCompanionVariant.WHITE_FLUFFY -> LUNA
      CatCompanionVariant.BLACK_TUXEDO -> BLACK_TUXEDO
      CatCompanionVariant.GREY_CAT -> GREY_CAT
      CatCompanionVariant.NONE -> LUNA
    }
}
