package neko.music.app.ui.seasonal.companion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class CatExpression {
  CALM,
  SLEEPY,
  CURIOUS,
  FOCUSED,
  INNOCENT,
  HAPPY,
  YAWN,
}

/**
 * Reusable mutable procedural rig pose solved every frame with zero heap allocations.
 * Normalized units scale cleanly with cat height (~36-40dp) so visuals remain crisp at every DPI.
 */
class CatPose {
  var facingDir: Float = 1f // +1 right, -1 left
  var bodyBobNormY: Float = 0f
  var bodyPitchRad: Float = 0f
  var sitBlend: Float = 0f // 0 = standing, 1 = seated
  var breatheScale: Float = 1f

  var headTiltRad: Float = 0f
  var headTurn: Float = 0f // -1 (far left) .. 0 (center/towards viewer) .. +1 (far right)
  var headOffsetNormY: Float = 0f
  var headOffsetNormX: Float = 0f

  var leftEarAngleRad: Float = 0f
  var rightEarAngleRad: Float = 0f

  var blinkOpenness: Float = 1f // 1 = open, 0 = closed
  var pupilOffsetX: Float = 0f
  var pupilOffsetY: Float = 0f
  var expression: CatExpression = CatExpression.CALM
  var innocentAccentAlpha: Float = 0f // subtle sweat/question glint

  var walkCycleRad: Float = 0f
  var strideAmplitude: Float = 0f // 0 idle .. 1 full walk/run

  var swipeArmAngleRad: Float = 0f // front paw strike arc
  var swipeReachNorm: Float = 0f
  var pawInspectBlend: Float = 0f
  var pawCleanPhase: Float = 0f

  var tailWavePhase: Float = 0f
  var tailLift: Float = 0.25f // -0.5 tucked .. +1.0 perky upright
  var tailWagAmp: Float = 0.22f
  // Secondary spring follow-through for natural tail lag on stops/leaps.
  var tailSpringOffset: Float = 0f
  var tailSpringVel: Float = 0f

  var whiskerSway: Float = 0f
  var celebrationHopY: Float = 0f
  var yawnAmount: Float = 0f
  var tailSpeedMultiplier: Float = 1f
  var tailAmpMultiplier: Float = 1f
  var tailLiftBias: Float = 0f

  fun resetToNeutral() {
    facingDir = 1f
    bodyBobNormY = 0f
    bodyPitchRad = 0f
    sitBlend = 0f
    breatheScale = 1f
    headTiltRad = 0f
    headTurn = 0.65f
    headOffsetNormY = 0f
    headOffsetNormX = 0f
    leftEarAngleRad = 0f
    rightEarAngleRad = 0f
    blinkOpenness = 1f
    pupilOffsetX = 0f
    pupilOffsetY = 0f
    expression = CatExpression.CALM
    innocentAccentAlpha = 0f
    walkCycleRad = 0f
    strideAmplitude = 0f
    swipeArmAngleRad = 0f
    swipeReachNorm = 0f
    pawInspectBlend = 0f
    pawCleanPhase = 0f
    tailWavePhase = 0f
    tailLift = 0.28f
    tailWagAmp = 0.22f
    tailSpringOffset = 0f
    tailSpringVel = 0f
    whiskerSway = 0f
    celebrationHopY = 0f
    yawnAmount = 0f
    tailSpeedMultiplier = 1f
    tailAmpMultiplier = 1f
    tailLiftBias = 0f
  }

  /** Updates damped spring follow-through so stops and jumps feel weight-driven, never robotic. */
  fun stepSecondaryMotion(dtSeconds: Float, horizontalVelNorm: Float) {
    tailWavePhase += dtSeconds * (2.6f * tailSpeedMultiplier + strideAmplitude * 3.8f)
    val targetLag = (-horizontalVelNorm * 0.14f).coerceIn(-0.45f, 0.45f)
    val stiffness = 28f
    val damping = 6.5f
    val accel = (targetLag - tailSpringOffset) * stiffness - tailSpringVel * damping
    tailSpringVel += accel * dtSeconds
    tailSpringOffset = (tailSpringOffset + tailSpringVel * dtSeconds).coerceIn(-0.6f, 0.6f)
    whiskerSway = sin(tailWavePhase * 1.4f) * 0.04f
  }
}

/**
 * Reusable pure-Kotlin procedural animation evaluators operating on a shared [CatPose].
 * Each distinct behavior (idle, walking, running, sitting, waking, blinking, looking around,
 * head tilt, sniffing, paw raise, paw swipe, celebrating, innocent expression, paw cleaning)
 * lives in its own focused helper so the state machine can compose & blend them seamlessly.
 */
object CatAnimations {

  fun lerp(a: Float, b: Float, t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return a + (b - a) * c
  }

  fun smoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
  }

  fun applyBreathingAndSettle(pose: CatPose, elapsed: Float, rate: Float = 1.6f) {
    pose.breatheScale = 1f + sin(elapsed * rate) * 0.025f
  }

  fun applySleeping(pose: CatPose, elapsed: Float, dt: Float) {
    applyBreathingAndSettle(pose, elapsed, rate = 1.15f)
    pose.sitBlend = lerp(pose.sitBlend, 1f, dt * 4f)
    pose.strideAmplitude = lerp(pose.strideAmplitude, 0f, dt * 7f)
    pose.bodyBobNormY = lerp(pose.bodyBobNormY, 0.14f + sin(elapsed * 1.15f) * 0.015f, dt * 5f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, 0.04f, dt * 4f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, 0.16f, dt * 4f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0.08f, dt * 4f)
    pose.headTurn = lerp(pose.headTurn, 0.35f, dt * 4f)
    pose.blinkOpenness = lerp(pose.blinkOpenness, 0.02f, dt * 10f)
    pose.leftEarAngleRad = lerp(pose.leftEarAngleRad, -0.06f, dt * 4f)
    pose.rightEarAngleRad = lerp(pose.rightEarAngleRad, 0.06f, dt * 4f)
    pose.tailLift = lerp(pose.tailLift, -0.25f, dt * 4f)
    pose.tailWagAmp = lerp(pose.tailWagAmp, 0.05f, dt * 4f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0f, dt * 8f)
    pose.pawInspectBlend = lerp(pose.pawInspectBlend, 0f, dt * 8f)
    pose.expression = CatExpression.SLEEPY
    pose.innocentAccentAlpha = lerp(pose.innocentAccentAlpha, 0f, dt * 8f)
  }

  fun applyWaking(pose: CatPose, progress: Float, elapsed: Float, dt: Float) {
    val stretch = sin(progress * PI.toFloat()).coerceAtLeast(0f)
    applyBreathingAndSettle(pose, elapsed)
    pose.sitBlend = lerp(pose.sitBlend, (1f - progress * 1.2f).coerceIn(0f, 1f), dt * 6f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, -0.14f * stretch, dt * 8f)
    pose.bodyBobNormY = lerp(pose.bodyBobNormY, -0.04f * stretch, dt * 8f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, -0.06f * stretch, dt * 8f)
    pose.headTiltRad = lerp(pose.headTiltRad, -0.10f * stretch, dt * 7f)
    pose.blinkOpenness = smoothStep((progress - 0.18f) / 0.5f)
    pose.tailLift = lerp(pose.tailLift, 0.55f, dt * 5f)
    pose.expression = CatExpression.CALM
  }

  fun applyIdle(pose: CatPose, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyBreathingAndSettle(pose, elapsed)
    pose.sitBlend = lerp(pose.sitBlend, 0f, dt * 5.5f)
    pose.strideAmplitude = lerp(pose.strideAmplitude, 0f, dt * 7f)
    pose.bodyBobNormY = lerp(pose.bodyBobNormY, sin(elapsed * 1.6f) * 0.014f, dt * 6f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, 0f, dt * 6f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, sin(elapsed * 1.6f) * 0.012f, dt * 6f)
    pose.headOffsetNormX = lerp(pose.headOffsetNormX, 0f, dt * 6f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0f, dt * 5f)
    pose.headTurn = lerp(pose.headTurn, 0.55f * pose.facingDir, dt * 4f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0f, dt * 9f)
    pose.swipeArmAngleRad = lerp(pose.swipeArmAngleRad, 0f, dt * 9f)
    pose.pawInspectBlend = lerp(pose.pawInspectBlend, 0f, dt * 7f)
    pose.tailLift = lerp(pose.tailLift, 0.34f, dt * 4f)
    pose.tailWagAmp = lerp(pose.tailWagAmp, 0.24f, dt * 4f)
    pose.blinkOpenness = blinkAmount
    pose.expression = CatExpression.CALM
    pose.innocentAccentAlpha = lerp(pose.innocentAccentAlpha, 0f, dt * 8f)
    pose.celebrationHopY = lerp(pose.celebrationHopY, 0f, dt * 8f)
    pose.yawnAmount = lerp(pose.yawnAmount, 0f, dt * 10f)
  }

  fun applySitting(pose: CatPose, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyBreathingAndSettle(pose, elapsed, rate = 1.4f)
    pose.sitBlend = lerp(pose.sitBlend, 1f, dt * 5f)
    pose.strideAmplitude = lerp(pose.strideAmplitude, 0f, dt * 8f)
    pose.bodyBobNormY = lerp(pose.bodyBobNormY, 0.07f + sin(elapsed * 1.4f) * 0.012f, dt * 6f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, -0.10f, dt * 5f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, -0.02f, dt * 6f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0f, dt * 5f)
    pose.headTurn = lerp(pose.headTurn, 0.25f * pose.facingDir, dt * 4f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0f, dt * 8f)
    pose.pawInspectBlend = lerp(pose.pawInspectBlend, 0f, dt * 6f)
    pose.tailLift = lerp(pose.tailLift, 0.14f, dt * 4f)
    pose.tailWagAmp = lerp(pose.tailWagAmp, 0.28f, dt * 4f)
    pose.blinkOpenness = blinkAmount
    pose.expression = CatExpression.CALM
    pose.innocentAccentAlpha = lerp(pose.innocentAccentAlpha, 0f, dt * 6f)
  }

  fun applyWalking(
    pose: CatPose,
    dt: Float,
    speedNorm: Float,
    slopeRad: Float,
    blinkAmount: Float,
  ) {
    val speed = speedNorm.coerceIn(0.35f, 1.3f)
    pose.walkCycleRad += dt * 10.5f * speed
    pose.strideAmplitude = lerp(pose.strideAmplitude, speed.coerceAtMost(1f), dt * 9f)
    pose.sitBlend = lerp(pose.sitBlend, 0f, dt * 9f)
    // Gentle double-bounce per stride cycle just like real feline gait
    val bounce = -abs(sin(pose.walkCycleRad)) * 0.06f * speed
    pose.bodyBobNormY = lerp(pose.bodyBobNormY, bounce, dt * 12f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, slopeRad.coerceIn(-0.28f, 0.28f), dt * 8f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, bounce * 0.65f, dt * 10f)
    pose.headOffsetNormX = lerp(pose.headOffsetNormX, 0.04f, dt * 8f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0f, dt * 8f)
    pose.headTurn = lerp(pose.headTurn, 0.78f * pose.facingDir, dt * 8f)
    pose.tailLift = lerp(pose.tailLift, 0.45f, dt * 6f)
    pose.tailWagAmp = lerp(pose.tailWagAmp, 0.18f, dt * 6f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0f, dt * 10f)
    pose.pawInspectBlend = lerp(pose.pawInspectBlend, 0f, dt * 10f)
    pose.blinkOpenness = blinkAmount
    pose.expression = CatExpression.FOCUSED
  }

  fun applyRunning(pose: CatPose, dt: Float, slopeRad: Float, blinkAmount: Float) {
    applyWalking(pose, dt, speedNorm = 1.45f, slopeRad = slopeRad, blinkAmount = blinkAmount)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, (slopeRad + 0.08f * pose.facingDir).coerceIn(-0.35f, 0.35f), dt * 10f)
    pose.tailLift = lerp(pose.tailLift, 0.62f, dt * 8f)
  }

  fun applyLookingAround(pose: CatPose, phase: Float, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount)
    val scan = sin(phase * 2f * PI.toFloat())
    pose.headTurn = lerp(pose.headTurn, scan * 0.75f, dt * 6f)
    pose.pupilOffsetX = scan * 0.45f
    pose.pupilOffsetY = -0.08f
    pose.leftEarAngleRad = -scan * 0.12f
    pose.rightEarAngleRad = scan * 0.12f
    pose.expression = CatExpression.CURIOUS
  }

  fun applyHeadTilt(pose: CatPose, targetTiltRad: Float, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount)
    pose.headTiltRad = lerp(pose.headTiltRad, targetTiltRad, dt * 7f)
    pose.headTurn = lerp(pose.headTurn, 0.32f * pose.facingDir, dt * 6f)
    pose.leftEarAngleRad = lerp(pose.leftEarAngleRad, 0.12f, dt * 6f)
    pose.expression = CatExpression.CURIOUS
  }

  fun applySniffing(pose: CatPose, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount)
    val pulse = sin(elapsed * 14f) * 0.03f
    pose.headOffsetNormX = lerp(pose.headOffsetNormX, 0.12f, dt * 8f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, 0.08f + pulse, dt * 8f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0.14f, dt * 7f)
    pose.whiskerSway += sin(elapsed * 18f) * 0.07f
    pose.expression = CatExpression.CURIOUS
  }

  fun applyPawRaise(pose: CatPose, elapsed: Float, progress: Float, dt: Float, blinkAmount: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount)
    val p = smoothStep(progress)
    pose.sitBlend = lerp(pose.sitBlend, 0.45f * p, dt * 8f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, -0.14f * p, dt * 9f)
    pose.swipeArmAngleRad = lerp(pose.swipeArmAngleRad, -1.25f * p, dt * 11f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0.25f * p, dt * 10f)
    pose.headTiltRad = lerp(pose.headTiltRad, -0.10f * p, dt * 7f)
    pose.leftEarAngleRad = lerp(pose.leftEarAngleRad, -0.18f * p, dt * 8f)
    pose.rightEarAngleRad = lerp(pose.rightEarAngleRad, 0.14f * p, dt * 8f)
    pose.tailLift = lerp(pose.tailLift, 0.72f, dt * 7f)
    pose.expression = CatExpression.FOCUSED
  }

  fun applyPawSwipe(pose: CatPose, progress: Float, dt: Float) {
    // 0..0.38 = high windup, 0.38..0.62 = fast snap through target, 0.62..1.0 = follow-through
    val p = progress.coerceIn(0f, 1f)
    val swingAngle =
      when {
        p < 0.35f -> lerp(-1.2f, -1.55f, p / 0.35f)
        p < 0.65f -> lerp(-1.55f, 1.05f, smoothStep((p - 0.35f) / 0.30f))
        else -> lerp(1.05f, 0.25f, smoothStep((p - 0.65f) / 0.35f))
      }
    val lunge =
      when {
        p < 0.35f -> -0.05f
        p < 0.65f -> lerp(-0.05f, 0.38f, smoothStep((p - 0.35f) / 0.30f))
        else -> lerp(0.38f, 0.08f, smoothStep((p - 0.65f) / 0.35f))
      }
    pose.sitBlend = lerp(pose.sitBlend, 0.2f, dt * 10f)
    pose.swipeArmAngleRad = swingAngle
    pose.swipeReachNorm = 0.85f * (1f - abs(p - 0.55f)).coerceIn(0.2f, 1f)
    pose.bodyPitchRad = lunge * 0.35f
    pose.headOffsetNormX = lunge * 0.45f
    pose.headTurn = 0.75f * pose.facingDir
    pose.blinkOpenness = if (p in 0.48f..0.68f) 0.35f else 1f
    pose.expression = CatExpression.FOCUSED
    pose.tailLift = 0.78f
  }

  fun applyCelebrating(pose: CatPose, progress: Float, elapsed: Float, dt: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount = 1f)
    val hop = sin(progress * PI.toFloat() * 2f).coerceAtLeast(0f)
    pose.celebrationHopY = -hop * 0.24f
    pose.tailLift = 0.92f
    pose.tailWagAmp = 0.55f
    pose.expression = CatExpression.HAPPY
  }

  fun applyInnocentExpression(
    pose: CatPose,
    progress: Float,
    elapsed: Float,
    dt: Float,
    blinkAmount: Float,
  ) {
    applySitting(pose, elapsed, dt, blinkAmount)
    // First look down at own paw, then turn towards user with wide-eyed innocent blinking!
    val lookUserPhase = ((progress - 0.25f) / 0.5f).coerceIn(0f, 1f)
    pose.headTurn = lerp(0.55f * pose.facingDir, 0.05f, smoothStep(lookUserPhase))
    pose.headTiltRad = lerp(0.18f, -0.14f, smoothStep(lookUserPhase))
    pose.pawInspectBlend = (1f - lookUserPhase * 0.7f).coerceIn(0.1f, 1f)
    pose.pupilOffsetX = lerp(0.22f * pose.facingDir, 0.16f, lookUserPhase)
    pose.pupilOffsetY = lerp(0.32f, -0.18f, lookUserPhase)
    pose.expression = CatExpression.INNOCENT
    pose.innocentAccentAlpha = sin(progress * PI.toFloat()).coerceIn(0f, 1f)
  }

  fun applyPawCleaning(pose: CatPose, elapsed: Float, dt: Float, blinkAmount: Float) {
    applySitting(pose, elapsed, dt, blinkAmount)
    pose.pawCleanPhase = elapsed
    val lickPulse = sin(elapsed * 8.5f)
    pose.pawInspectBlend = 0.95f
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, 0.12f + lickPulse * 0.04f, dt * 8f)
    pose.headTiltRad = lerp(pose.headTiltRad, 0.18f, dt * 7f)
    pose.headTurn = lerp(pose.headTurn, 0.35f * pose.facingDir, dt * 6f)
    pose.blinkOpenness = if (lickPulse > 0.35f) 0.15f else blinkAmount
    pose.expression = CatExpression.HAPPY
  }

  fun applyYawning(pose: CatPose, progress: Float, elapsed: Float, dt: Float) {
    applySitting(pose, elapsed, dt, blinkAmount = 1f)
    val openCurve = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
    pose.yawnAmount = openCurve
    pose.headTiltRad = lerp(pose.headTiltRad, -0.14f * openCurve, dt * 7f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, -0.04f * openCurve, dt * 7f)
    pose.blinkOpenness = (1f - openCurve * 0.85f).coerceIn(0.12f, 1f)
    pose.leftEarAngleRad = lerp(pose.leftEarAngleRad, -0.15f * openCurve, dt * 7f)
    pose.rightEarAngleRad = lerp(pose.rightEarAngleRad, 0.15f * openCurve, dt * 7f)
    pose.expression = CatExpression.YAWN
  }

  fun applyStretching(pose: CatPose, progress: Float, elapsed: Float, dt: Float, blinkAmount: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount)
    val arc = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
    pose.bodyPitchRad = lerp(pose.bodyPitchRad, 0.22f * arc, dt * 8f)
    pose.headOffsetNormY = lerp(pose.headOffsetNormY, 0.14f * arc, dt * 8f)
    pose.headOffsetNormX = lerp(pose.headOffsetNormX, 0.12f * arc, dt * 8f)
    pose.tailLift = lerp(pose.tailLift, 0.82f * arc, dt * 7f)
    pose.swipeReachNorm = lerp(pose.swipeReachNorm, 0.35f * arc, dt * 8f)
    pose.blinkOpenness = (1f - arc * 0.65f).coerceIn(0.25f, 1f)
    pose.expression = CatExpression.HAPPY
  }

  fun applyPlayfulHop(pose: CatPose, progress: Float, elapsed: Float, dt: Float) {
    applyIdle(pose, elapsed, dt, blinkAmount = 1f)
    val hop = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceAtLeast(0f)
    pose.celebrationHopY = -hop * 0.22f
    pose.swipeArmAngleRad = -0.65f * hop
    pose.tailLift = 0.72f
    pose.tailWagAmp = 0.45f
    pose.expression = CatExpression.CURIOUS
  }
}
