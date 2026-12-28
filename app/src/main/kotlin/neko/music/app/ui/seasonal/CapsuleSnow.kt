package neko.music.app.ui.seasonal

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class CapsuleBounds(
  val id: String,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
  val cornerRadiusPx: Float,
) {
  val width: Float
    get() = (right - left).coerceAtLeast(0f)

  val height: Float
    get() = (bottom - top).coerceAtLeast(0f)

  fun effectiveCornerRadius(): Float =
    cornerRadiusPx.coerceIn(0f, minOf(width * 0.5f, height * 0.5f))

  fun isValid(): Boolean = width > 24f && height > 12f
}

class CapsuleSnowball(
  val id: Int,
  var xRatio: Float,
  var targetXRatio: Float,
  var radiusPx: Float,
  /** Vertical offset above the resting surface (`0f` = resting on capsule top, negative = lifted). */
  var yOffsetPx: Float = 0f,
  var vxPxPerSec: Float = 0f,
  var vyPxPerSec: Float = 0f,
  var isCarried: Boolean = false,
  var rollAngleRad: Float = 0f,
  var wobblePhase: Float = 0f,
)

class CapsuleSnowman(
  val id: Int,
  var xRatio: Float,
  /** 2 = two stacked snowballs, 3 = full three-ball snowman with hat & scarf. */
  var stage: Int = 2,
  var baseRadiusPx: Float,
  var hopOffsetPx: Float = 0f,
  var hopVelocityPxPerSec: Float = 0f,
  var swayPhaseRad: Float = 0f,
)

/**
 * Visible snow debris left behind on a capsule after a snowman is knocked down (scattered snow
 * mound + fallen carrot/coal accessories) so there is clear evidence the snowman was there.
 */
class SnowRemnantPile(
  val id: Int,
  val xRatio: Float,
  var widthPx: Float,
  var heightPx: Float,
  val hasCarrot: Boolean,
  val carrotAngleDeg: Float,
  var remainingLifetimeSec: Float = 35f,
)

data class SnowmanEvent(
  val capsuleId: String,
  val snowmanId: Int,
  val xRatio: Float,
  val stage: Int,
)

data class SnowmanBreakResult(
  val capsuleId: String,
  val originX: Float,
  val originY: Float,
  val scatteredBallCount: Int,
)

class CapsuleSnowDrift(
  var bounds: CapsuleBounds,
  binCount: Int = DEFAULT_BIN_COUNT,
) {
  val bins: FloatArray = FloatArray(binCount)
  val snowballs: MutableList<CapsuleSnowball> = ArrayList(6)
  val snowmen: MutableList<CapsuleSnowman> = ArrayList(2)
  val remnants: MutableList<SnowRemnantPile> = ArrayList(3)

  var maxDriftPx: Float = 1f

  fun totalSnowAmount(): Float {
    var sum = 0f
    for (i in bins.indices) sum += bins[i]
    return sum
  }

  fun hasAnyInteractiveSnow(): Boolean =
    snowballs.isNotEmpty() || snowmen.isNotEmpty() || totalSnowAmount() > MIN_INTERACTIVE_TOTAL_SNOW

  fun usableSpan(): Pair<Float, Float> {
    val r = bounds.effectiveCornerRadius()
    // Follow ~78% of each rounded shoulder arc so snow curves cleanly around pill ends
    // without clinging to near-vertical side walls.
    val inset = (r * 0.22f).coerceAtMost(bounds.width * 0.14f)
    val start = bounds.left + inset
    val end = (bounds.right - inset).coerceAtLeast(start + 1f)
    return start to end
  }

  /**
   * Exact Y coordinate of the curved pill top outline at horizontal position [xPx].
   */
  fun surfaceYAtX(xPx: Float): Float {
    val r = bounds.effectiveCornerRadius()
    if (r <= 0.5f) return bounds.top
    val leftArcCenter = bounds.left + r
    val rightArcCenter = bounds.right - r
    val dx =
      when {
        xPx < leftArcCenter -> leftArcCenter - xPx
        xPx > rightArcCenter -> xPx - rightArcCenter
        else -> return bounds.top
      }.coerceIn(0f, r)
    val verticalDrop = r - sqrt((r * r - dx * dx).coerceAtLeast(0f))
    return bounds.top + verticalDrop
  }

  /**
   * Approximate surface slope angle in radians at [xPx] so walking companions lean naturally
   * along rounded capsule shoulders.
   */
  fun surfaceSlopeRadAtX(xPx: Float): Float {
    val eps = 3f
    val y0 = surfaceYAtX(xPx - eps)
    val y1 = surfaceYAtX(xPx + eps)
    return kotlin.math.atan2(y1 - y0, eps * 2f)
  }

  fun xForRatio(xRatio: Float): Float {
    val usable = usableSpan()
    return usable.first + xRatio.coerceIn(0.04f, 0.96f) * (usable.second - usable.first)
  }

  fun ratioForX(xPx: Float): Float {
    val (start, end) = usableSpan()
    val width = (end - start).coerceAtLeast(1f)
    return ((xPx - start) / width).coerceIn(0.04f, 0.96f)
  }

  fun xForIndex(index: Int): Float {
    val (start, end) = usableSpan()
    if (bins.size <= 1) return (start + end) * 0.5f
    val t = index.coerceIn(0, bins.lastIndex).toFloat() / (bins.size - 1).toFloat()
    return start + t * (end - start)
  }

  fun edgeEnvelope(index: Int): Float {
    if (bins.size <= 1) return 1f
    val t = index.toFloat() / (bins.size - 1).toFloat()
    return sin(t * PI).toFloat().coerceIn(0.18f, 1f)
  }

  fun binIndexForX(xPx: Float): Int {
    val (start, end) = usableSpan()
    val span = (end - start).coerceAtLeast(1f)
    val norm = ((xPx - start) / span).coerceIn(0f, 0.9999f)
    return (norm * bins.size).toInt().coerceIn(0, bins.lastIndex)
  }

  fun driftHeightAtX(xPx: Float): Float {
    if (bins.isEmpty()) return 0f
    return bins[binIndexForX(xPx)]
  }

  fun depositAtX(xPx: Float, amountPx: Float, maxCapPx: Float) {
    maxDriftPx = maxCapPx.coerceAtLeast(1.5f)
    val center = binIndexForX(xPx)
    addClamped(center, amountPx)
    if (center - 1 >= 0) addClamped(center - 1, amountPx * 0.55f)
    if (center + 1 < bins.size) addClamped(center + 1, amountPx * 0.55f)
  }

  private fun addClamped(index: Int, delta: Float) {
    val cap = maxDriftPx * edgeEnvelope(index)
    bins[index] = (bins[index] + delta).coerceIn(0f, cap)
  }

  /**
   * Consumes accumulated drift near [xPx] and returns how much snow was gathered (in px sum).
   */
  fun scoopAroundX(xPx: Float, radiusBins: Int = 3): Float {
    val center = binIndexForX(xPx)
    var gathered = 0f
    val from = (center - radiusBins).coerceAtLeast(0)
    val to = (center + radiusBins).coerceAtMost(bins.lastIndex)
    for (i in from..to) {
      val dist = abs(i - center)
      val factor = (1f - dist.toFloat() / (radiusBins + 1).toFloat()).coerceIn(0.25f, 1f)
      val take = bins[i] * factor
      bins[i] = (bins[i] - take).coerceAtLeast(0f)
      gathered += take
    }
    return gathered
  }

  fun clear() {
    bins.fill(0f)
    snowballs.clear()
    snowmen.clear()
    remnants.clear()
  }

  companion object {
    const val DEFAULT_BIN_COUNT = 32
    const val MIN_INTERACTIVE_TOTAL_SNOW = 3.5f
  }
}

/**
 * Manages subtle snow accumulation strictly along registered curved capsules, rolling drift into
 * snowballs, carrying snowballs in 2D, building snowmen, and leaving scatter evidence after
 * snowman destruction.
 */
class CapsuleSnowManager {
  val drifts: LinkedHashMap<String, CapsuleSnowDrift> = LinkedHashMap()

  private val pendingEvents: ArrayDeque<SnowmanEvent> = ArrayDeque()
  private var nextItemId = 1

  fun drainSnowmanEvents(out: MutableList<SnowmanEvent>) {
    while (pendingEvents.isNotEmpty()) {
      out.add(pendingEvents.removeFirst())
    }
  }

  fun peekNextEvent(): SnowmanEvent? = pendingEvents.firstOrNull()

  fun updateCapsules(activeCapsules: Map<String, CapsuleBounds>, density: Float) {
    val maxCapPx = MAX_DRIFT_HEIGHT_DP * density
    val iter = drifts.entries.iterator()
    while (iter.hasNext()) {
      val entry = iter.next()
      if (!activeCapsules.containsKey(entry.key)) {
        iter.remove()
      }
    }
    for ((id, bounds) in activeCapsules) {
      if (!bounds.isValid()) {
        drifts.remove(id)
        continue
      }
      val existing = drifts[id]
      if (existing == null) {
        drifts[id] = CapsuleSnowDrift(bounds).apply { maxDriftPx = maxCapPx }
      } else {
        existing.bounds = bounds
        existing.maxDriftPx = maxCapPx
      }
    }
  }

  fun clearAll() {
    drifts.clear()
    pendingEvents.clear()
  }

  fun tryAccumulateFlake(flake: Snowflake, density: Float): Boolean {
    if (drifts.isEmpty()) return false
    val maxCapPx = MAX_DRIFT_HEIGHT_DP * density
    for (drift in drifts.values) {
      val (start, end) = drift.usableSpan()
      if (flake.x in start..end) {
        val currentDrift = drift.driftHeightAtX(flake.x)
        val capsuleSurfaceY = drift.surfaceYAtX(flake.x)
        val snowTopY = capsuleSurfaceY - currentDrift
        if (flake.y >= snowTopY && flake.y <= capsuleSurfaceY + flake.radiusPx * 2.2f) {
          val depositAmount =
            when (flake.layer) {
              SnowflakeLayer.SMALL -> 0.28f * density
              SnowflakeLayer.MEDIUM -> 0.48f * density
              SnowflakeLayer.LARGE -> 0.72f * density
            }
          drift.depositAtX(flake.x, depositAmount, maxCapPx)
          return true
        }
      }
    }
    return false
  }

  fun step(dtSeconds: Float, density: Float) {
    if (dtSeconds <= 0f || drifts.isEmpty()) return
    for (drift in drifts.values) {
      for (i in 0 until drift.snowballs.size) {
        val ball = drift.snowballs[i]
        if (!ball.isCarried) {
          if (abs(ball.vxPxPerSec) > 1f) {
            val currentX = drift.xForRatio(ball.xRatio)
            val nextX = currentX + ball.vxPxPerSec * dtSeconds
            val nextRatio = drift.ratioForX(nextX)
            ball.xRatio = nextRatio
            ball.targetXRatio = nextRatio
            ball.rollAngleRad += (ball.vxPxPerSec * dtSeconds) / ball.radiusPx.coerceAtLeast(1f)
            // Surface friction damping
            ball.vxPxPerSec *= (1f - (dtSeconds * 4.5f).coerceAtMost(0.95f))
            if (nextRatio <= 0.05f || nextRatio >= 0.95f) {
              ball.vxPxPerSec = -ball.vxPxPerSec * 0.4f
            }
          } else {
            ball.vxPxPerSec = 0f
            val diff = ball.targetXRatio - ball.xRatio
            if (abs(diff) > 0.002f) {
              val step = diff * (dtSeconds * 10f).coerceAtMost(1f)
              ball.xRatio += step
              ball.rollAngleRad += (step * drift.bounds.width) / ball.radiusPx.coerceAtLeast(1f)
            } else {
              ball.xRatio = ball.targetXRatio
            }
          }

          if (ball.yOffsetPx < 0f || ball.vyPxPerSec != 0f) {
            ball.vyPxPerSec += GRAVITY_DP_PER_SEC2 * density * dtSeconds
            ball.yOffsetPx += ball.vyPxPerSec * dtSeconds
            if (ball.yOffsetPx >= 0f) {
              ball.yOffsetPx = 0f
              ball.vyPxPerSec = 0f
            }
          }
        }
        ball.wobblePhase += dtSeconds * 3.5f
      }

      for (i in 0 until drift.snowmen.size) {
        val man = drift.snowmen[i]
        man.swayPhaseRad += dtSeconds * 2.2f
        if (man.hopOffsetPx > 0f || man.hopVelocityPxPerSec != 0f) {
          man.hopOffsetPx += man.hopVelocityPxPerSec * dtSeconds
          man.hopVelocityPxPerSec -= 420f * density * dtSeconds
          if (man.hopOffsetPx <= 0f) {
            man.hopOffsetPx = 0f
            man.hopVelocityPxPerSec = 0f
          }
        }
      }

      // Gently flatten remnant snow heaps very slowly over time
      val remIter = drift.remnants.iterator()
      while (remIter.hasNext()) {
        val pile = remIter.next()
        pile.remainingLifetimeSec -= dtSeconds
        if (pile.remainingLifetimeSec <= 0f) {
          remIter.remove()
        }
      }
    }
  }

  fun findNearestSnowman(preferredCapsuleId: String? = null): Pair<String, CapsuleSnowman>? {
    if (!preferredCapsuleId.isNullOrBlank()) {
      drifts[preferredCapsuleId]?.snowmen?.firstOrNull()?.let { return preferredCapsuleId to it }
    }
    for ((capsuleId, drift) in drifts) {
      val man = drift.snowmen.firstOrNull()
      if (man != null) return capsuleId to man
    }
    return null
  }

  fun findSnowmanById(capsuleId: String, snowmanId: Int): CapsuleSnowman? =
    drifts[capsuleId]?.snowmen?.firstOrNull { it.id == snowmanId }

  /**
   * Destroys a completed snowman (typically triggered at the cat companion's paw swipe impact
   * frame). Converts the snowman into scattered snowballs, deposits a messy snow mound directly
   * into the drift bins, and leaves a [SnowRemnantPile] as evidence the snowman existed.
   */
  fun destroySnowman(
    capsuleId: String,
    snowmanId: Int,
    density: Float,
    swipeDirectionSign: Float = 1f,
  ): SnowmanBreakResult? {
    val drift = drifts[capsuleId] ?: return null
    val idx = drift.snowmen.indexOfFirst { it.id == snowmanId }
    if (idx < 0) return null
    val man = drift.snowmen.removeAt(idx)

    val centerX = drift.xForRatio(man.xRatio)
    val surfaceY = drift.surfaceYAtX(centerX)
    val maxCapPx = MAX_DRIFT_HEIGHT_DP * density

    // Leave concentrated snow pile evidence across surrounding drift bins.
    drift.depositAtX(centerX, amountPx = maxCapPx * 0.9f, maxCapPx = maxCapPx)
    drift.depositAtX(centerX - 10f * density, amountPx = maxCapPx * 0.5f, maxCapPx = maxCapPx)
    drift.depositAtX(centerX + 10f * density, amountPx = maxCapPx * 0.5f, maxCapPx = maxCapPx)

    if (drift.remnants.size >= MAX_REMNANTS_PER_CAPSULE) {
      drift.remnants.removeAt(0)
    }
    drift.remnants.add(
      SnowRemnantPile(
        id = nextItemId++,
        xRatio = man.xRatio,
        widthPx = man.baseRadiusPx * 3.1f,
        heightPx = (man.baseRadiusPx * 0.52f).coerceIn(4f * density, 7.5f * density),
        hasCarrot = true,
        carrotAngleDeg = if (swipeDirectionSign >= 0f) -22f else 24f,
      )
    )

    // Scatter 2-3 surviving snowballs so the user keeps their snowballs to play/rebuild with!
    val ballCount = if (man.stage >= 3) 3 else 2
    val scatterRadii =
      if (ballCount == 3) {
        floatArrayOf(man.baseRadiusPx * 0.85f, man.baseRadiusPx * 0.68f, man.baseRadiusPx * 0.56f)
      } else {
        floatArrayOf(man.baseRadiusPx * 0.84f, man.baseRadiusPx * 0.66f)
      }

    val spanWidth = (drift.usableSpan().second - drift.usableSpan().first).coerceAtLeast(1f)
    for (b in 0 until ballCount) {
      if (drift.snowballs.size >= MAX_SNOWBALLS_PER_CAPSULE) {
        drift.snowballs.removeAt(0)
      }
      val dir = if (b == 0) swipeDirectionSign else if (b == 1) -swipeDirectionSign else swipeDirectionSign * 0.5f
      val startX = (centerX + dir * (6f + b * 5f) * density)
      val ratio = drift.ratioForX(startX)
      val radius = scatterRadii[b].coerceIn(MIN_SNOWBALL_RADIUS_DP * density, MAX_SNOWBALL_RADIUS_DP * density)
      val nudgeVx = dir * (55f + b * 28f) * density
      val nudgeVy = -(65f + b * 22f) * density
      drift.snowballs.add(
        CapsuleSnowball(
          id = nextItemId++,
          xRatio = ratio,
          targetXRatio = (ratio + (dir * 18f * density) / spanWidth).coerceIn(0.06f, 0.94f),
          radiusPx = radius,
          yOffsetPx = -4f * density,
          vxPxPerSec = nudgeVx,
          vyPxPerSec = nudgeVy,
        )
      )
    }

    return SnowmanBreakResult(
      capsuleId = capsuleId,
      originX = centerX,
      originY = surfaceY - man.baseRadiusPx * 1.4f,
      scatteredBallCount = ballCount,
    )
  }

  fun canInteractAt(capsuleId: String, xPx: Float, yPx: Float, density: Float): Boolean {
    val drift = drifts[capsuleId] ?: return false
    val hitRadius = TAP_HIT_RADIUS_DP * density
    for (man in drift.snowmen) {
      val manX = drift.xForRatio(man.xRatio)
      val manSurfaceY = drift.surfaceYAtX(manX)
      if (abs(xPx - manX) <= hitRadius * 1.45f && abs(yPx - (manSurfaceY - man.baseRadiusPx)) <= hitRadius * 2.1f) {
        return true
      }
    }
    for (ball in drift.snowballs) {
      val (ballX, ballY) = snowballCenter(drift, ball)
      if (hypot(xPx - ballX, yPx - ballY) <= hitRadius * 1.25f) return true
    }
    val (start, end) = drift.usableSpan()
    if (xPx in start..end) {
      val surfaceY = drift.surfaceYAtX(xPx)
      if (abs(yPx - surfaceY) <= hitRadius) {
        val localBin = drift.binIndexForX(xPx)
        for (i in (localBin - 2).coerceAtLeast(0)..(localBin + 2).coerceAtMost(drift.bins.lastIndex)) {
          if (drift.bins[i] >= MIN_INTERACTIVE_BIN_DP * density) return true
        }
      }
    }
    return false
  }

  fun snowballCenter(drift: CapsuleSnowDrift, ball: CapsuleSnowball): Pair<Float, Float> {
    val cx = drift.xForRatio(ball.xRatio)
    val cy = drift.surfaceYAtX(cx) - ball.radiusPx * 0.72f + ball.yOffsetPx
    return cx to cy
  }

  fun onTap(capsuleId: String, xPx: Float, yPx: Float, density: Float): Boolean {
    val drift = drifts[capsuleId] ?: return false
    val hitRadius = TAP_HIT_RADIUS_DP * density

    for (man in drift.snowmen) {
      val manX = drift.xForRatio(man.xRatio)
      if (abs(xPx - manX) <= hitRadius * 1.45f) {
        man.hopVelocityPxPerSec = 115f * density
        return true
      }
    }

    val tappedBall =
      drift.snowballs.minByOrNull { ball ->
        val (bx, by) = snowballCenter(drift, ball)
        hypot(xPx - bx, yPx - by)
      }?.takeIf { ball ->
        val (bx, by) = snowballCenter(drift, ball)
        hypot(xPx - bx, yPx - by) <= hitRadius
      }
    if (tappedBall != null) {
      tappedBall.vyPxPerSec = -65f * density
      return true
    }

    val gathered = drift.scoopAroundX(xPx, radiusBins = 4)
    if (gathered >= MIN_SCOOP_TO_FORM_BALL * density || drift.totalSnowAmount() >= MIN_SCOOP_TO_FORM_BALL * density) {
      val radius =
        (MIN_SNOWBALL_RADIUS_DP * density + gathered * 0.16f)
          .coerceIn(MIN_SNOWBALL_RADIUS_DP * density, MAX_SNOWBALL_RADIUS_DP * density)
      val ratio = drift.ratioForX(xPx)
      if (drift.snowballs.size >= MAX_SNOWBALLS_PER_CAPSULE) {
        drift.snowballs.removeAt(0)
      }
      drift.snowballs.add(
        CapsuleSnowball(
          id = nextItemId++,
          xRatio = ratio,
          targetXRatio = ratio,
          radiusPx = radius,
        )
      )
      return true
    }
    return false
  }

  fun beginDrag(capsuleId: String, xPx: Float, yPx: Float, density: Float): Int? {
    val drift = drifts[capsuleId] ?: return null
    val hitRadius = TAP_HIT_RADIUS_DP * density

    val existing =
      drift.snowballs.minByOrNull { ball ->
        val (bx, by) = snowballCenter(drift, ball)
        hypot(xPx - bx, yPx - by)
      }?.takeIf { ball ->
        val (bx, by) = snowballCenter(drift, ball)
        hypot(xPx - bx, yPx - by) <= hitRadius * 1.3f
      }
    if (existing != null) {
      existing.isCarried = true
      existing.vxPxPerSec = 0f
      existing.vyPxPerSec = 0f
      return existing.id
    }

    val gathered = drift.scoopAroundX(xPx, radiusBins = 3)
    if (gathered >= MIN_ROLLOVER_SCOOP * density) {
      if (drift.snowballs.size >= MAX_SNOWBALLS_PER_CAPSULE) {
        drift.snowballs.removeAt(0)
      }
      val radius =
        (MIN_SNOWBALL_RADIUS_DP * density + gathered * 0.16f)
          .coerceIn(MIN_SNOWBALL_RADIUS_DP * density, MAX_SNOWBALL_RADIUS_DP * density)
      val ratio = drift.ratioForX(xPx)
      val created =
        CapsuleSnowball(
          id = nextItemId++,
          xRatio = ratio,
          targetXRatio = ratio,
          radiusPx = radius,
          isCarried = true,
        )
      drift.snowballs.add(created)
      return created.id
    }
    return null
  }

  fun updateDrag(
    capsuleId: String,
    ballId: Int,
    dragDeltaXPx: Float,
    dragDeltaYPx: Float,
    density: Float,
  ) {
    val drift = drifts[capsuleId] ?: return
    val ball = drift.snowballs.firstOrNull { it.id == ballId } ?: return
    val currentX = drift.xForRatio(ball.xRatio)
    val nextX = currentX + dragDeltaXPx
    val nextRatio = drift.ratioForX(nextX)
    ball.xRatio = nextRatio
    ball.targetXRatio = nextRatio

    val maxLiftPx = MAX_CARRY_LIFT_DP * density
    ball.yOffsetPx = (ball.yOffsetPx + dragDeltaYPx).coerceIn(-maxLiftPx, 0f)

    val nearSurface = ball.yOffsetPx > -10f * density
    if (nearSurface) {
      ball.rollAngleRad += dragDeltaXPx / ball.radiusPx.coerceAtLeast(1f)
      val gathered = drift.scoopAroundX(nextX, radiusBins = 2)
      if (gathered > 0f) {
        val growth = gathered * 0.16f
        ball.radiusPx = (ball.radiusPx + growth).coerceAtMost(MAX_SNOWBALL_RADIUS_DP * density)
      }
    }
  }

  fun endDrag(capsuleId: String, ballId: Int, density: Float) {
    val drift = drifts[capsuleId] ?: return
    val ball = drift.snowballs.firstOrNull { it.id == ballId } ?: return
    ball.isCarried = false

    val (bx, by) = snowballCenter(drift, ball)
    val stackTolerancePx = STACK_DROP_TOLERANCE_DP * density

    // 1. Check if dropped onto an existing 2-ball Snowman to upgrade it to stage 3.
    val targetMan =
      drift.snowmen.firstOrNull { man ->
        val manX = drift.xForRatio(man.xRatio)
        val manSurfaceY = drift.surfaceYAtX(manX)
        man.stage < 3 &&
          abs(manX - bx) <= man.baseRadiusPx * 1.6f + stackTolerancePx &&
          by <= manSurfaceY + 4f * density &&
          by >= manSurfaceY - man.baseRadiusPx * 4.5f - stackTolerancePx
      }
    if (targetMan != null) {
      drift.snowballs.remove(ball)
      targetMan.stage = 3
      targetMan.hopVelocityPxPerSec = 125f * density
      pendingEvents.addLast(SnowmanEvent(capsuleId, targetMan.id, targetMan.xRatio, targetMan.stage))
      return
    }

    // 2. Check if manually dropped onto another Snowball to stack them into a Snowman.
    val targetBall =
      drift.snowballs
        .filter { it.id != ball.id }
        .minByOrNull { other ->
          val (ox, oy) = snowballCenter(drift, other)
          hypot(bx - ox, by - oy)
        }
        ?.takeIf { other ->
          val (ox, oy) = snowballCenter(drift, other)
          val reach = ball.radiusPx + other.radiusPx + stackTolerancePx
          hypot(bx - ox, by - oy) <= reach
        }

    if (targetBall != null) {
      drift.snowballs.remove(ball)
      drift.snowballs.remove(targetBall)
      val baseRadius = maxOf(ball.radiusPx, targetBall.radiusPx)
      spawnOrUpgradeSnowman(capsuleId, drift, targetBall.xRatio, baseRadius, density)
    }
  }

  private fun spawnOrUpgradeSnowman(
    capsuleId: String,
    drift: CapsuleSnowDrift,
    xRatio: Float,
    ballRadiusPx: Float,
    density: Float,
  ) {
    val existing =
      drift.snowmen.firstOrNull {
        abs(drift.xForRatio(it.xRatio) - drift.xForRatio(xRatio)) <=
          STACK_DROP_TOLERANCE_DP * 1.5f * density && it.stage < 3
      }
    if (existing != null) {
      existing.stage = 3
      existing.hopVelocityPxPerSec = 125f * density
      pendingEvents.addLast(SnowmanEvent(capsuleId, existing.id, existing.xRatio, existing.stage))
      return
    }
    // Fold any old remnant near the new snowman into the build cleanly.
    drift.remnants.removeAll { abs(it.xRatio - xRatio) < 0.14f }
    if (drift.snowmen.size >= MAX_SNOWMEN_PER_CAPSULE) {
      drift.snowmen.removeAt(0)
    }
    val created =
      CapsuleSnowman(
        id = nextItemId++,
        xRatio = xRatio.coerceIn(0.08f, 0.92f),
        stage = 2,
        baseRadiusPx =
          maxOf(ballRadiusPx, MIN_SNOWMAN_BASE_RADIUS_DP * density)
            .coerceIn(MIN_SNOWBALL_RADIUS_DP * density, MAX_SNOWBALL_RADIUS_DP * density),
        hopVelocityPxPerSec = 110f * density,
      )
    drift.snowmen.add(created)
    pendingEvents.addLast(SnowmanEvent(capsuleId, created.id, created.xRatio, created.stage))
  }

  companion object {
    const val MAX_DRIFT_HEIGHT_DP = 4.5f
    const val MIN_SNOWBALL_RADIUS_DP = 7.5f
    const val BASE_SNOWBALL_RADIUS_DP = 8.5f
    const val MAX_SNOWBALL_RADIUS_DP = 13.5f
    const val MIN_SNOWMAN_BASE_RADIUS_DP = 9.0f
    const val STACK_DROP_TOLERANCE_DP = 16f
    const val TAP_HIT_RADIUS_DP = 24f
    const val MAX_CARRY_LIFT_DP = 96f
    const val GRAVITY_DP_PER_SEC2 = 420f
    const val MIN_INTERACTIVE_BIN_DP = 0.8f
    const val MIN_SCOOP_TO_FORM_BALL = 1.6f
    const val MIN_ROLLOVER_SCOOP = 0.8f
    const val MAX_SNOWBALLS_PER_CAPSULE = 6
    const val MAX_SNOWMEN_PER_CAPSULE = 2
    const val MAX_REMNANTS_PER_CAPSULE = 3
  }
}
