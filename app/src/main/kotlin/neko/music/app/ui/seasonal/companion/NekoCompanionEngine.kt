package neko.music.app.ui.seasonal.companion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import neko.music.app.constants.CatCompanionVariant
import neko.music.app.ui.seasonal.CapsuleSnowDrift
import neko.music.app.ui.seasonal.CapsuleSnowManager
import neko.music.app.ui.seasonal.CapsuleSnowman
import neko.music.app.ui.seasonal.Snowflake
import neko.music.app.ui.seasonal.SnowmanBreakResult
import neko.music.app.ui.seasonal.SnowmanEvent

enum class CatState {
  SLEEPING,
  WAKING,
  IDLE,
  PATROLLING,
  SPOTTING_SNOWMAN,
  APPROACHING,
  LEAPING,
  INSPECTING,
  WINDUP,
  PAW_SWIPE,
  SNOWMAN_BREAK,
  INNOCENT_REACTION,
  PAW_CLEANING,
  SITTING,
}

enum class IdleMicroBehavior {
  NONE,
  LOOK_AROUND,
  HEAD_TILT,
  SNIFF,
  REACT_TO_FLAKE,
  YAWN,
  STRETCH,
  PLAYFUL_HOP,
}

/**
 * Lightweight pre-allocated particle emitted on snowman impact so the destruction reuses existing
 * Canvas draw paths without per-frame allocations.
 */
class SnowBurstParticle {
  var active: Boolean = false
  var x: Float = 0f
  var y: Float = 0f
  var vx: Float = 0f
  var vy: Float = 0f
  var radiusPx: Float = 3f
  var alpha: Float = 1f
  var ageSec: Float = 0f
  var maxLifeSec: Float = 0.8f
}

/**
 * Central state controller for the Neko companion, completely independent of Android Canvas drawing.
 * Handles multi-capsule placement, natural cooldown-gated idle life, contour-following movement,
 * and exact impact-frame synchronization for snowman destruction.
 */
class NekoCompanionEngine(
  private val random: Random = Random.Default,
) {
  var activeVariant: CatCompanionVariant = CatCompanionVariant.NONE
    private set

  var personality: CatPersonalityProfile = CatPersonalityCatalog.LUNA
    private set

  var state: CatState = CatState.IDLE
    private set

  val pose: CatPose = CatPose()

  var activeCapsuleId: String? = null
    private set

  var xRatio: Float = 0.22f
    private set

  /** Absolute Y offset during inter-capsule leaps (`0f` = standing directly on [activeCapsuleId] contour). */
  var leapOffsetX: Float = 0f
    private set

  var leapOffsetY: Float = 0f
    private set

  val burstParticles: Array<SnowBurstParticle> = Array(MAX_BURST_PARTICLES) { SnowBurstParticle() }

  private var stateElapsed: Float = 0f
  private var totalElapsed: Float = 0f

  // Blink controller
  private var blinkTimer: Float = 3.2f
  private var blinkProgress: Float = 0f
  private var isBlinking: Boolean = false

  // Idle behavior cooldown controller
  private var idleActionCooldown: Float = 5.5f
  private var activeIdleMicro: IdleMicroBehavior = IdleMicroBehavior.NONE
  private var idleMicroTimer: Float = 0f
  private var idleMicroDuration: Float = 1.6f
  private var idleTargetTiltRad: Float = 0.14f
  private var sleepInactivityTimer: Float = 0f

  // Snowman target tracking
  private var targetCapsuleId: String? = null
  private var targetSnowmanId: Int = -1
  private var impactFiredForCurrentSwipe: Boolean = false

  // Multi-capsule leap state
  private var leapFromX: Float = 0f
  private var leapFromY: Float = 0f
  private var leapDestCapsuleId: String? = null
  private var leapDestXRatio: Float = 0.5f
  private var leapProgress: Float = 0f

  // Occasional subtle patrol target
  private var patrolTargetRatio: Float = 0.5f
  private var patrolSpeedPxPerSec: Float = 32f

  private val drainedEvents = ArrayList<SnowmanEvent>(4)

  fun isEnabled(): Boolean = activeVariant != CatCompanionVariant.NONE

  fun setVariant(variant: CatCompanionVariant) {
    if (activeVariant == variant) return
    activeVariant = variant
    personality = CatPersonalityCatalog.forVariant(variant)
    pose.tailSpeedMultiplier = personality.tailSpeedScale
    pose.tailAmpMultiplier = personality.tailAmpScale
    pose.tailLiftBias = personality.tailLiftOffset
    if (variant == CatCompanionVariant.NONE) {
      resetTransientState(clearPosition = true)
    } else {
      idleActionCooldown =
        personality.idleCooldownMinSec +
          random.nextFloat() * (personality.idleCooldownMaxSec - personality.idleCooldownMinSec)
      if (activeCapsuleId == null) {
        resetTransientState(clearPosition = false)
      }
    }
  }

  /**
   * Cancels in-progress interactions safely (e.g., navigating into Settings or backgrounding)
   * without corrupting pose or leaving orphaned targets.
   */
  fun resetTransientState(clearPosition: Boolean = false) {
    targetCapsuleId = null
    targetSnowmanId = -1
    impactFiredForCurrentSwipe = false
    leapProgress = 0f
    leapOffsetX = 0f
    leapOffsetY = 0f
    leapDestCapsuleId = null
    activeIdleMicro = IdleMicroBehavior.NONE
    state = CatState.IDLE
    stateElapsed = 0f
    pose.resetToNeutral()
    if (clearPosition) {
      activeCapsuleId = null
      xRatio = 0.22f
      for (p in burstParticles) p.active = false
    }
  }

  /** Triggered when the user builds or upgrades a completed snowman. */
  fun onSnowmanCompleted(capsuleId: String, snowmanId: Int) {
    if (!isEnabled()) return
    targetCapsuleId = capsuleId
    targetSnowmanId = snowmanId
    impactFiredForCurrentSwipe = false
    sleepInactivityTimer = 0f

    if (state == CatState.SLEEPING) {
      transitionTo(CatState.WAKING)
    } else if (state != CatState.PAW_SWIPE && state != CatState.WINDUP && state != CatState.SNOWMAN_BREAK) {
      transitionTo(CatState.SPOTTING_SNOWMAN)
    }
  }

  /** Triggered on direct tap on the cat (non-blocking elsewhere). */
  fun onTappedByUser(): Boolean {
    if (!isEnabled()) return false
    sleepInactivityTimer = 0f
    when (state) {
      CatState.SLEEPING -> transitionTo(CatState.WAKING)
      CatState.WINDUP, CatState.PAW_SWIPE, CatState.SNOWMAN_BREAK, CatState.LEAPING -> return true
      else -> {
        pose.celebrationHopY = -0.18f
        activeIdleMicro = IdleMicroBehavior.HEAD_TILT
        idleTargetTiltRad = if (random.nextBoolean()) 0.20f else -0.20f
        idleMicroDuration = 1.4f
        idleMicroTimer = 0f
      }
    }
    return true
  }

  fun onSnowflakeNearby(flake: Snowflake, manager: CapsuleSnowManager) {
    if (!isEnabled() || state != CatState.IDLE || activeIdleMicro != IdleMicroBehavior.NONE) return
    val drift = manager.drifts[activeCapsuleId] ?: return
    val catX = drift.xForRatio(xRatio)
    val catY = drift.surfaceYAtX(catX)
    val trackRange = if (personality.tracksSnowflakesClosely) 58f else 34f
    if (abs(flake.x - catX) < trackRange && abs(flake.y - catY) < 48f) {
      // Observant cats (Tuxedo / Tabby) smoothly track nearby snowflakes with their eyes.
      if (personality.tracksSnowflakesClosely) {
        pose.pupilOffsetX = ((flake.x - catX) / trackRange).coerceIn(-0.45f, 0.45f)
        pose.pupilOffsetY = -0.28f
      }
      if (idleActionCooldown < 1.6f && random.nextFloat() < personality.flakePlayChance) {
        activeIdleMicro =
          if (personality.flakePlayChance > 0.5f && random.nextFloat() < 0.45f) {
            IdleMicroBehavior.PLAYFUL_HOP
          } else {
            IdleMicroBehavior.REACT_TO_FLAKE
          }
        idleMicroTimer = 0f
        idleMicroDuration = 1.15f
        pose.leftEarAngleRad = -0.18f * personality.earAlertness
      }
    }
  }

  /** Computes current screen-space root anchor `(x, surfaceY)` for rendering and tap hit-testing. */
  fun currentAnchorPx(manager: CapsuleSnowManager): Pair<Float, Float>? {
    val capId = activeCapsuleId ?: return null
    val drift = manager.drifts[capId] ?: return null
    val baseX = drift.xForRatio(xRatio)
    val baseY = drift.surfaceYAtX(baseX)
    return if (state == CatState.LEAPING) {
      (baseX + leapOffsetX) to (baseY + leapOffsetY)
    } else {
      baseX to baseY
    }
  }

  fun step(dtSeconds: Float, manager: CapsuleSnowManager, density: Float) {
    if (dtSeconds <= 0f) return
    totalElapsed += dtSeconds
    stepBurstParticles(dtSeconds, density)

    if (!isEnabled()) return

    val drifts = manager.drifts
    if (drifts.isEmpty()) {
      resetTransientState(clearPosition = false)
      return
    }

    // Drain newly completed snowman notifications cleanly from CapsuleSnowManager.
    drainedEvents.clear()
    manager.drainSnowmanEvents(drainedEvents)
    for (i in 0 until drainedEvents.size) {
      val evt = drainedEvents[i]
      if (evt.stage >= 2) {
        onSnowmanCompleted(evt.capsuleId, evt.snowmanId)
      }
    }

    ensureValidActiveCapsule(drifts)

    val capId = activeCapsuleId ?: return
    val drift = drifts[capId] ?: return

    // If idle/sitting/sleeping and a snowman already exists somewhere on capsules, notice it!
    if (targetSnowmanId < 0 &&
      (state == CatState.IDLE || state == CatState.SITTING || state == CatState.PATROLLING)
    ) {
      val found = manager.findNearestSnowman(capId)
      if (found != null && found.second.stage >= 2) {
        onSnowmanCompleted(found.first, found.second.id)
      }
    }

    val blinkOpenness = stepBlink(dtSeconds)
    var horizontalVelNorm = 0f

    stateElapsed += dtSeconds

    when (state) {
      CatState.SLEEPING -> {
        CatAnimations.applySleeping(pose, totalElapsed, dtSeconds)
      }

      CatState.WAKING -> {
        val dur = 0.85f
        val p = (stateElapsed / dur).coerceIn(0f, 1f)
        CatAnimations.applyWaking(pose, p, totalElapsed, dtSeconds)
        if (p >= 1f) {
          if (targetSnowmanId >= 0) transitionTo(CatState.SPOTTING_SNOWMAN) else transitionTo(CatState.IDLE)
        }
      }

      CatState.IDLE -> {
        sleepInactivityTimer += dtSeconds
        stepIdleMicroBehavior(dtSeconds, blinkOpenness)
        if (sleepInactivityTimer >= personality.sleepTimeoutSec) {
          transitionTo(CatState.SLEEPING)
        } else if (idleActionCooldown <= 0f) {
          pickNextCalmBehavior(drift, density)
        } else {
          idleActionCooldown -= dtSeconds
        }
      }

      CatState.PATROLLING -> {
        val currentX = drift.xForRatio(xRatio)
        val targetX = drift.xForRatio(patrolTargetRatio)
        val delta = targetX - currentX
        if (abs(delta) <= 4f * density) {
          transitionTo(if (random.nextFloat() < 0.6f) CatState.SITTING else CatState.IDLE)
        } else {
          val dir = if (delta >= 0f) 1f else -1f
          pose.facingDir = dir
          val stepPx = dir * patrolSpeedPxPerSec * density * dtSeconds
          xRatio = drift.ratioForX(currentX + stepPx)
          horizontalVelNorm = dir * 0.6f
          val slope = drift.surfaceSlopeRadAtX(drift.xForRatio(xRatio))
          CatAnimations.applyWalking(pose, dtSeconds, speedNorm = 0.68f, slopeRad = slope, blinkAmount = blinkOpenness)
        }
      }

      CatState.SPOTTING_SNOWMAN -> {
        val target = resolveTargetSnowman(manager)
        if (target == null) {
          cancelTargetToIdle()
        } else {
          val (tCapId, man) = target
          val tDrift = drifts[tCapId]!!
          val targetX = tDrift.xForRatio(man.xRatio)
          val catX = drift.xForRatio(xRatio)
          if (tCapId == capId) {
            pose.facingDir = if (targetX >= catX) 1f else -1f
          }
          pose.expression = CatExpression.CURIOUS
          CatAnimations.applyHeadTilt(
            pose,
            targetTiltRad = 0.16f * pose.facingDir,
            elapsed = totalElapsed,
            dt = dtSeconds,
            blinkAmount = blinkOpenness,
          )
          pose.pupilOffsetX = 0.35f * pose.facingDir
          if (stateElapsed >= 0.45f) {
            if (tCapId != capId) {
              beginLeapToCapsule(drift, tDrift, man.xRatio)
            } else {
              transitionTo(CatState.APPROACHING)
            }
          }
        }
      }

      CatState.LEAPING -> {
        val destId = leapDestCapsuleId
        val destDrift = if (destId != null) drifts[destId] else null
        if (destDrift == null) {
          cancelTargetToIdle()
        } else {
          leapProgress = (leapProgress + dtSeconds / 0.52f).coerceIn(0f, 1f)
          val destX = destDrift.xForRatio(leapDestXRatio)
          val destY = destDrift.surfaceYAtX(destX)
          val t = leapProgress
          val currentLerpX = CatAnimations.lerp(leapFromX, destX, t)
          val arcLift = -sin(t * PI.toFloat()) * 42f * density
          val currentLerpY = CatAnimations.lerp(leapFromY, destY, t) + arcLift

          val anchorX = drift.xForRatio(xRatio)
          val anchorY = drift.surfaceYAtX(anchorX)
          leapOffsetX = currentLerpX - anchorX
          leapOffsetY = currentLerpY - anchorY
          pose.facingDir = if (destX >= leapFromX) 1f else -1f
          horizontalVelNorm = pose.facingDir * 1.4f
          CatAnimations.applyRunning(pose, dtSeconds, slopeRad = -0.25f * sin(t * PI.toFloat()), blinkAmount = blinkOpenness)
          if (leapProgress >= 1f) {
            activeCapsuleId = destId
            xRatio = destDrift.ratioForX(destX)
            leapOffsetX = 0f
            leapOffsetY = 0f
            leapDestCapsuleId = null
            transitionTo(if (targetSnowmanId >= 0) CatState.APPROACHING else CatState.IDLE)
          }
        }
      }

      CatState.APPROACHING -> {
        val target = resolveTargetSnowman(manager)
        if (target == null) {
          cancelTargetToIdle()
        } else {
          val (tCapId, man) = target
          if (tCapId != capId) {
            val tDrift = drifts[tCapId]
            if (tDrift != null) beginLeapToCapsule(drift, tDrift, man.xRatio) else cancelTargetToIdle()
          } else {
            val catX = drift.xForRatio(xRatio)
            val manX = drift.xForRatio(man.xRatio)
            val strikeOffsetPx = man.baseRadiusPx + STRIKE_DISTANCE_DP * density
            val standX =
              if (catX <= manX) {
                (manX - strikeOffsetPx).coerceAtLeast(drift.usableSpan().first)
              } else {
                (manX + strikeOffsetPx).coerceAtMost(drift.usableSpan().second)
              }
            val delta = standX - catX
            pose.facingDir = if (manX >= catX) 1f else -1f
            if (abs(delta) <= 4.5f * density) {
              transitionTo(CatState.INSPECTING)
            } else {
              val walkDir = if (delta >= 0f) 1f else -1f
              val stepPx =
                walkDir * APPROACH_SPEED_DP_PER_SEC * personality.approachSpeedScale * density * dtSeconds
              xRatio = drift.ratioForX(catX + stepPx)
              horizontalVelNorm = walkDir * personality.approachSpeedScale
              val slope = drift.surfaceSlopeRadAtX(drift.xForRatio(xRatio))
              CatAnimations.applyWalking(
                pose,
                dtSeconds,
                speedNorm = 0.95f * personality.approachSpeedScale,
                slopeRad = slope,
                blinkAmount = blinkOpenness,
              )
            }
          }
        }
      }

      CatState.INSPECTING -> {
        val target = resolveTargetSnowman(manager)
        if (target == null) {
          cancelTargetToIdle()
        } else {
          val manX = drift.xForRatio(target.second.xRatio)
          pose.facingDir = if (manX >= drift.xForRatio(xRatio)) 1f else -1f
          val dur = personality.inspectDurationSec
          if (stateElapsed < dur * 0.48f) {
            CatAnimations.applyHeadTilt(
              pose,
              -0.20f * personality.headMotionScale,
              totalElapsed,
              dtSeconds,
              blinkOpenness,
            )
          } else {
            CatAnimations.applySniffing(pose, totalElapsed, dtSeconds, blinkOpenness)
          }
          pose.pupilOffsetX = 0.35f * pose.facingDir
          if (stateElapsed >= dur) {
            transitionTo(CatState.WINDUP)
          }
        }
      }

      CatState.WINDUP -> {
        val target = resolveTargetSnowman(manager)
        if (target == null) {
          cancelTargetToIdle()
        } else {
          val dur = personality.windupDurationSec
          val p = (stateElapsed / dur).coerceIn(0f, 1f)
          CatAnimations.applyPawRaise(pose, totalElapsed, p, dtSeconds, blinkOpenness)
          if (p >= 1f) {
            transitionTo(CatState.PAW_SWIPE)
          }
        }
      }

      CatState.PAW_SWIPE -> {
        val dur = 0.44f
        val p = (stateElapsed / dur).coerceIn(0f, 1f)
        CatAnimations.applyPawSwipe(pose, p, dtSeconds)

        // Exact animation-frame impact trigger (NOT an arbitrary timer).
        if (!impactFiredForCurrentSwipe && p >= IMPACT_NORMALIZED_PROGRESS) {
          impactFiredForCurrentSwipe = true
          val broken =
            manager.destroySnowman(
              capsuleId = capId,
              snowmanId = targetSnowmanId,
              density = density,
              swipeDirectionSign = pose.facingDir,
            )
          if (broken != null) {
            spawnBreakBurst(broken.originX, broken.originY, density)
          }
          targetSnowmanId = -1
          targetCapsuleId = null
        }

        if (p >= 1f) {
          transitionTo(CatState.SNOWMAN_BREAK)
        }
      }

      CatState.SNOWMAN_BREAK -> {
        val dur = 0.45f
        val p = (stateElapsed / dur).coerceIn(0f, 1f)
        CatAnimations.applyCelebrating(pose, p, totalElapsed, dtSeconds)
        if (p >= 1f) {
          transitionTo(CatState.INNOCENT_REACTION)
        }
      }

      CatState.INNOCENT_REACTION -> {
        val dur = personality.innocentDurationSec
        val p = (stateElapsed / dur).coerceIn(0f, 1f)
        CatAnimations.applyInnocentExpression(pose, p, totalElapsed, dtSeconds, blinkOpenness)
        if (p >= 1f) {
          transitionTo(
            if (random.nextFloat() < 0.45f) CatState.PAW_CLEANING else CatState.SITTING
          )
        }
      }

      CatState.PAW_CLEANING -> {
        val dur = 1.9f
        val p = (stateElapsed / dur).coerceIn(0f, 1f)
        CatAnimations.applyPawCleaning(pose, totalElapsed, dtSeconds, blinkOpenness)
        if (p >= 1f) {
          transitionTo(CatState.SITTING)
        }
      }

      CatState.SITTING -> {
        CatAnimations.applySitting(pose, totalElapsed, dtSeconds, blinkOpenness)
        if (stateElapsed >= personality.sitDurationSec) {
          if (random.nextFloat() < personality.sleepChanceAfterSit) {
            transitionTo(CatState.SLEEPING)
          } else {
            transitionTo(CatState.IDLE)
          }
        }
      }
    }

    pose.stepSecondaryMotion(dtSeconds, horizontalVelNorm)
  }

  private fun transitionTo(next: CatState) {
    state = next
    stateElapsed = 0f
    if (next == CatState.IDLE) {
      activeIdleMicro = IdleMicroBehavior.NONE
      idleActionCooldown =
        personality.idleCooldownMinSec +
          random.nextFloat() * (personality.idleCooldownMaxSec - personality.idleCooldownMinSec)
    }
  }

  private fun cancelTargetToIdle() {
    targetSnowmanId = -1
    targetCapsuleId = null
    impactFiredForCurrentSwipe = false
    leapDestCapsuleId = null
    leapOffsetX = 0f
    leapOffsetY = 0f
    transitionTo(CatState.IDLE)
  }

  private fun ensureValidActiveCapsule(drifts: Map<String, CapsuleSnowDrift>) {
    val current = activeCapsuleId
    if (current != null && drifts.containsKey(current)) return

    // Evaluate available capsules cleanly: prefer top exposed capsule (`mini_player_capsule` if
    // present, else `nav_capsule`), avoiding blind hardcoding.
    val preferred =
      drifts["mini_player_capsule"]
        ?: drifts["nav_capsule"]
        ?: drifts.values.minByOrNull { it.bounds.top }
    activeCapsuleId = preferred?.bounds?.id
    if (activeCapsuleId != null) {
      xRatio = xRatio.coerceIn(0.14f, 0.86f)
    }
  }

  private fun resolveTargetSnowman(manager: CapsuleSnowManager): Pair<String, CapsuleSnowman>? {
    val tCap = targetCapsuleId ?: return null
    val man = manager.findSnowmanById(tCap, targetSnowmanId) ?: return null
    if (man.stage < 2) return null
    return tCap to man
  }

  private fun beginLeapToCapsule(
    fromDrift: CapsuleSnowDrift,
    toDrift: CapsuleSnowDrift,
    snowmanXRatio: Float,
  ) {
    val currentX = fromDrift.xForRatio(xRatio)
    leapFromX = currentX
    leapFromY = fromDrift.surfaceYAtX(currentX)
    leapDestCapsuleId = toDrift.bounds.id
    val offset = if (snowmanXRatio > 0.5f) -0.14f else 0.14f
    leapDestXRatio = (snowmanXRatio + offset).coerceIn(0.12f, 0.88f)
    leapProgress = 0f
    leapOffsetX = 0f
    leapOffsetY = 0f
    transitionTo(CatState.LEAPING)
  }

  private fun stepIdleMicroBehavior(dtSeconds: Float, blinkOpenness: Float) {
    if (activeIdleMicro == IdleMicroBehavior.NONE) {
      CatAnimations.applyIdle(pose, totalElapsed, dtSeconds, blinkOpenness)
      return
    }
    idleMicroTimer += dtSeconds
    val p = (idleMicroTimer / idleMicroDuration).coerceIn(0f, 1f)
    when (activeIdleMicro) {
      IdleMicroBehavior.LOOK_AROUND ->
        CatAnimations.applyLookingAround(pose, p, totalElapsed, dtSeconds, blinkOpenness)
      IdleMicroBehavior.HEAD_TILT ->
        CatAnimations.applyHeadTilt(pose, idleTargetTiltRad, totalElapsed, dtSeconds, blinkOpenness)
      IdleMicroBehavior.SNIFF ->
        CatAnimations.applySniffing(pose, totalElapsed, dtSeconds, blinkOpenness)
      IdleMicroBehavior.REACT_TO_FLAKE ->
        CatAnimations.applyHeadTilt(pose, -0.12f * personality.headMotionScale, totalElapsed, dtSeconds, blinkOpenness)
      IdleMicroBehavior.YAWN ->
        CatAnimations.applyYawning(pose, p, totalElapsed, dtSeconds)
      IdleMicroBehavior.STRETCH ->
        CatAnimations.applyStretching(pose, p, totalElapsed, dtSeconds, blinkOpenness)
      IdleMicroBehavior.PLAYFUL_HOP ->
        CatAnimations.applyPlayfulHop(pose, p, totalElapsed, dtSeconds)
      IdleMicroBehavior.NONE -> Unit
    }
    if (p >= 1f) {
      activeIdleMicro = IdleMicroBehavior.NONE
      idleActionCooldown =
        personality.idleCooldownMinSec +
          random.nextFloat() * (personality.idleCooldownMaxSec - personality.idleCooldownMinSec)
    }
  }

  private fun pickNextCalmBehavior(drift: CapsuleSnowDrift, density: Float) {
    val totalWeight =
      personality.lookAroundWeight +
        personality.headTiltWeight +
        personality.sitWeight +
        personality.pawCleanWeight +
        personality.sniffWeight +
        personality.patrolWeight +
        personality.yawnWeight +
        personality.stretchWeight +
        personality.playfulHopWeight
    var cursor = random.nextFloat() * totalWeight.coerceAtLeast(0.01f)

    fun choose(w: Float): Boolean {
      if (cursor < w) return true
      cursor -= w
      return false
    }

    when {
      choose(personality.lookAroundWeight) -> {
        activeIdleMicro = IdleMicroBehavior.LOOK_AROUND
        idleMicroTimer = 0f
        idleMicroDuration = 1.7f
      }
      choose(personality.headTiltWeight) -> {
        activeIdleMicro = IdleMicroBehavior.HEAD_TILT
        idleTargetTiltRad = (if (random.nextBoolean()) 0.18f else -0.18f) * personality.headMotionScale
        idleMicroTimer = 0f
        idleMicroDuration = 1.35f
      }
      choose(personality.sitWeight) -> transitionTo(CatState.SITTING)
      choose(personality.pawCleanWeight) -> transitionTo(CatState.PAW_CLEANING)
      choose(personality.sniffWeight) -> {
        activeIdleMicro = IdleMicroBehavior.SNIFF
        idleMicroTimer = 0f
        idleMicroDuration = 1.25f
      }
      choose(personality.yawnWeight) -> {
        activeIdleMicro = IdleMicroBehavior.YAWN
        idleMicroTimer = 0f
        idleMicroDuration = 1.55f
      }
      choose(personality.stretchWeight) -> {
        activeIdleMicro = IdleMicroBehavior.STRETCH
        idleMicroTimer = 0f
        idleMicroDuration = 1.75f
      }
      choose(personality.playfulHopWeight) -> {
        activeIdleMicro = IdleMicroBehavior.PLAYFUL_HOP
        idleMicroTimer = 0f
        idleMicroDuration = 0.72f
      }
      else -> {
        val shift = (if (xRatio > 0.5f) -1f else 1f) * (0.14f + random.nextFloat() * 0.18f)
        patrolTargetRatio = (xRatio + shift).coerceIn(0.14f, 0.86f)
        patrolSpeedPxPerSec = 26f * personality.approachSpeedScale
        transitionTo(CatState.PATROLLING)
      }
    }
    idleActionCooldown =
      personality.idleCooldownMinSec +
        random.nextFloat() * (personality.idleCooldownMaxSec - personality.idleCooldownMinSec)
  }

  private fun stepBlink(dtSeconds: Float): Float {
    if (!isBlinking) {
      blinkTimer -= dtSeconds
      if (blinkTimer <= 0f) {
        isBlinking = true
        blinkProgress = 0f
      }
      return 1f
    }
    blinkProgress += dtSeconds / personality.blinkDurationSec.coerceAtLeast(0.08f)
    if (blinkProgress >= 1f) {
      isBlinking = false
      blinkTimer =
        personality.blinkMinSec +
          random.nextFloat() * (personality.blinkMaxSec - personality.blinkMinSec)
      return 1f
    }
    return 1f - sin(blinkProgress * PI.toFloat()).pow(1.1f)
  }

  private fun spawnBreakBurst(originX: Float, originY: Float, density: Float) {
    var spawned = 0
    for (i in burstParticles.indices) {
      if (spawned >= 16) break
      val p = burstParticles[i]
      if (!p.active) {
        val angle = (-PI * 0.95 + random.nextDouble() * PI * 0.9).toFloat()
        val speed = (38f + random.nextFloat() * 72f) * density
        p.active = true
        p.x = originX + (random.nextFloat() - 0.5f) * 8f * density
        p.y = originY + (random.nextFloat() - 0.5f) * 8f * density
        p.vx = kotlin.math.cos(angle) * speed
        p.vy = kotlin.math.sin(angle) * speed - 22f * density
        p.radiusPx = (1.6f + random.nextFloat() * 2.4f) * density
        p.alpha = 0.95f
        p.ageSec = 0f
        p.maxLifeSec = 0.55f + random.nextFloat() * 0.35f
        spawned++
      }
    }
  }

  private fun stepBurstParticles(dtSeconds: Float, density: Float) {
    for (i in burstParticles.indices) {
      val p = burstParticles[i]
      if (!p.active) continue
      p.ageSec += dtSeconds
      if (p.ageSec >= p.maxLifeSec) {
        p.active = false
        continue
      }
      p.vy += 240f * density * dtSeconds
      p.x += p.vx * dtSeconds
      p.y += p.vy * dtSeconds
      p.alpha = (1f - p.ageSec / p.maxLifeSec).coerceIn(0f, 1f)
    }
  }

  companion object {
    const val MAX_BURST_PARTICLES = 24
    const val IMPACT_NORMALIZED_PROGRESS = 0.58f
    const val STRIKE_DISTANCE_DP = 17f
    const val APPROACH_SPEED_DP_PER_SEC = 58f
    const val SLEEP_TIMEOUT_SEC = 28f
    const val CAT_BASE_HEIGHT_DP = 36f
  }
}
