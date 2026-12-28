package neko.music.app.ui.seasonal.newyear.animation

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import neko.music.app.ui.seasonal.newyear.NewYearConfig
import neko.music.app.ui.seasonal.newyear.NewYearFireworkPaletteConfig

/**
 * Procedural fireworks physics & burst engine with object pooling, ascending launch shells, weighted
 * burst patterns, time-sampled silky trails, and consistent baseline particle count + speed.
 */
class NewYearFireworksEngine(
  val config: NewYearConfig = NewYearConfig(),
  val palette: NewYearFireworkPaletteConfig = NewYearFireworkPaletteConfig(),
  randomSeed: Long? = null,
) {
  private var random: Random = if (randomSeed != null) Random(randomSeed) else Random.Default

  private val maxTotalParticles = config.maxSimultaneousBursts * config.burstParticleCount
  val particles: Array<FireworkParticle> = Array(maxTotalParticles) { FireworkParticle() }
  val bursts: Array<FireworkBurstState> = Array(config.maxSimultaneousBursts) { FireworkBurstState() }
  val rockets: Array<FireworkRocket> = Array(config.maxSimultaneousBursts) { FireworkRocket() }

  var nextBurstCooldownSec: Float = 0.06f
    private set

  var totalBurstsSpawned: Int = 0
    private set

  fun reseed(seed: Long?) {
    random = if (seed != null) Random(seed) else Random.Default
  }

  fun reset() {
    for (p in particles) p.active = false
    for (b in bursts) b.active = false
    for (r in rockets) r.active = false
    nextBurstCooldownSec = 0.06f
    totalBurstsSpawned = 0
  }

  fun activeParticleCount(): Int {
    var count = 0
    for (i in particles.indices) {
      if (particles[i].active) count++
    }
    return count
  }

  fun activeBurstCount(): Int {
    var count = 0
    for (i in bursts.indices) {
      if (bursts[i].active) count++
    }
    for (i in rockets.indices) {
      if (rockets[i].active) count++
    }
    return count
  }

  /** Spawns an immediate opening salvo + staggered rocket launch for Stage 2 reveal. */
  fun triggerOpeningSalvo(widthPx: Float, heightPx: Float, density: Float) {
    if (widthPx <= 0f || heightPx <= 0f) return
    spawnBurst(
      widthPx = widthPx,
      heightPx = heightPx,
      density = density,
      avoidCenterText = true,
      forcedX = widthPx * 0.27f,
      forcedY = heightPx * 0.27f,
    )
    spawnBurst(
      widthPx = widthPx,
      heightPx = heightPx,
      density = density,
      avoidCenterText = true,
      forcedX = widthPx * 0.73f,
      forcedY = heightPx * 0.23f,
    )
    spawnRocket(widthPx, heightPx, avoidCenterText = true)
    nextBurstCooldownSec = randomInRange(config.burstIntervalRangeSec) * 0.7f
  }

  fun step(
    dtSeconds: Float,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    densityMultiplier: Float = 1.0f,
    avoidCenterText: Boolean = true,
  ) {
    if (widthPx <= 0f || heightPx <= 0f || dtSeconds <= 0f) return
    val dt = dtSeconds.coerceIn(0f, MAX_STEP_DELTA_SEC)

    nextBurstCooldownSec -= dt
    if (nextBurstCooldownSec <= 0f) {
      val allowedBursts =
        (config.maxSimultaneousBursts * densityMultiplier.coerceIn(0.4f, 1.5f))
          .toInt()
          .coerceIn(2, config.maxSimultaneousBursts)
      if (activeBurstCount() < allowedBursts) {
        // Launch mortar rockets for natural upward arc before detonation.
        spawnRocket(widthPx, heightPx, avoidCenterText = avoidCenterText)
        nextBurstCooldownSec =
          if (random.nextFloat() < 0.28f && activeBurstCount() + 1 < allowedBursts) {
            0.14f + random.nextFloat() * 0.16f
          } else {
            randomInRange(config.burstIntervalRangeSec) / densityMultiplier.coerceIn(0.5f, 1.5f)
          }
      } else {
        nextBurstCooldownSec = 0.20f
      }
    }

    // Step ascending rockets and detonate when they reach apex.
    for (i in rockets.indices) {
      val r = rockets[i]
      if (!r.active) continue
      r.elapsedSec += dt
      val progress = (r.elapsedSec / r.flightDurationSec).coerceIn(0f, 1f)
      val prevT = ((r.elapsedSec - 0.045f) / r.flightDurationSec).coerceIn(0f, 1f)
      val easeOut = 1f - (1f - progress).pow(1.65f)
      val prevEaseOut = 1f - (1f - prevT).pow(1.65f)

      r.currentX = r.startX + (r.targetX - r.startX) * easeOut
      r.currentY = r.startY + (r.targetY - r.startY) * easeOut
      r.prevX = r.startX + (r.targetX - r.startX) * prevEaseOut
      r.prevY = r.startY + (r.targetY - r.startY) * prevEaseOut

      if (progress >= 1f) {
        r.active = false
        spawnBurst(
          widthPx = widthPx,
          heightPx = heightPx,
          density = density,
          avoidCenterText = avoidCenterText,
          forcedX = r.targetX,
          forcedY = r.targetY,
          forcedColor = r.colorArgb,
        )
      }
    }

    for (i in bursts.indices) {
      val b = bursts[i]
      if (!b.active) continue
      b.ageSec += dt
      if (b.ageSec >= b.maxAgeSec) {
        b.active = false
      }
    }

    for (i in particles.indices) {
      val p = particles[i]
      if (!p.active) continue
      p.ageSec += dt
      if (p.ageSec >= p.maxLifeSec) {
        p.active = false
        continue
      }

      // Exponential frame-rate-independent air drag + downward gravity acceleration.
      val dragFactor = kotlin.math.exp(-p.dragPerSec * dt)
      p.vx *= dragFactor
      p.vy = p.vy * dragFactor + p.gravityPxPerSec2 * dt
      p.x += p.vx * dt
      p.y += p.vy * dt

      p.trailSampleTimerSec += dt
      if (p.trailSampleTimerSec >= TRAIL_SAMPLE_INTERVAL_SEC) {
        p.trailSampleTimerSec = 0f
        p.pushTrailPoint(p.x, p.y)
      }

      val lifeRatio = (p.ageSec / p.maxLifeSec).coerceIn(0f, 1f)
      val fade = (1f - lifeRatio).pow(1.35f)
      val flicker =
        if (p.isWillowSpark && lifeRatio > 0.35f) {
          0.55f + 0.45f * sin(p.ageSec * 24f + p.twinklePhase)
        } else if (lifeRatio > 0.65f) {
          0.72f + 0.28f * sin(p.ageSec * 28f + p.twinklePhase)
        } else {
          1f
        }
      p.opacity = (fade * flicker).coerceIn(0f, 1f)
    }
  }

  private fun spawnRocket(
    widthPx: Float,
    heightPx: Float,
    avoidCenterText: Boolean,
  ): FireworkRocket? {
    val slot = rockets.firstOrNull { !it.active } ?: return null
    val (targetX, targetY) = pickSafeRandomPosition(widthPx, heightPx, avoidCenterText)
    val startX = (targetX + (random.nextFloat() - 0.5f) * widthPx * 0.14f)
      .coerceIn(widthPx * 0.10f, widthPx * 0.90f)
    val startY = heightPx * (0.86f + random.nextFloat() * 0.10f)
    val colors = palette.colorsArgb
    val color = colors[random.nextInt(colors.size)]

    slot.active = true
    slot.startX = startX
    slot.startY = startY
    slot.targetX = targetX
    slot.targetY = targetY
    slot.currentX = startX
    slot.currentY = startY
    slot.prevX = startX
    slot.prevY = startY
    slot.elapsedSec = 0f
    slot.flightDurationSec = 0.36f + random.nextFloat() * 0.20f
    slot.colorArgb = color
    return slot
  }

  /**
   * Spawns a burst at random screen-safe coordinates (or forced coordinates) using the fixed
   * [NewYearConfig.burstParticleCount] and fixed [NewYearConfig.baselineInitialSpeedDpPerSec].
   */
  fun spawnBurst(
    widthPx: Float,
    heightPx: Float,
    density: Float,
    avoidCenterText: Boolean = true,
    forcedX: Float? = null,
    forcedY: Float? = null,
    forcedColor: Int? = null,
  ): FireworkBurstState? {
    val burstSlot = bursts.firstOrNull { !it.active } ?: return null
    val pattern = pickWeightedPattern()
    val (originX, originY) =
      if (forcedX != null && forcedY != null) {
        forcedX to forcedY
      } else {
        pickSafeRandomPosition(widthPx, heightPx, avoidCenterText)
      }

    val colors = palette.colorsArgb
    val primaryColor =
      forcedColor
        ?: if (pattern == FireworkPattern.WILLOW) {
          0xFFE8C872.toInt()
        } else {
          colors[random.nextInt(colors.size)]
        }
    val secondaryColor = colors.filter { it != primaryColor }.ifEmpty { colors.toList() }.let {
      it[random.nextInt(it.size)]
    }

    val baseGravity = randomInRange(config.gravityRangeDpPerSec2) * density
    val baseLife =
      if (pattern == FireworkPattern.WILLOW) {
        config.particleLifetimeRangeSec.endInclusive
      } else {
        randomInRange(config.particleLifetimeRangeSec)
      }
    val trailLength =
      if (pattern == FireworkPattern.WILLOW) {
        config.trailLengthRange.last
      } else {
        random.nextInt(config.trailLengthRange.first, config.trailLengthRange.last + 1)
      }

    val initialSpeedPx = config.baselineInitialSpeedDpPerSec * density
    val totalCount = config.burstParticleCount

    var allocated = 0
    for (i in particles.indices) {
      if (allocated >= totalCount) break
      val p = particles[i]
      if (p.active) continue

      val indexRatio = allocated.toFloat() / totalCount.toFloat()
      val angleRad =
        when (pattern) {
          FireworkPattern.RING -> {
            val innerSplit = (totalCount * 0.30f).toInt().coerceAtLeast(1)
            if (allocated < innerSplit) {
              (allocated.toFloat() / innerSplit.toFloat()) * (2.0 * PI).toFloat()
            } else {
              ((allocated - innerSplit).toFloat() / (totalCount - innerSplit).toFloat()) * (2.0 * PI).toFloat()
            }
          }
          FireworkPattern.MIXED_BURST -> {
            val coreSplit = totalCount / 3
            if (allocated < coreSplit) {
              (allocated.toFloat() / coreSplit.toFloat()) * (2.0 * PI).toFloat()
            } else {
              ((allocated - coreSplit).toFloat() / (totalCount - coreSplit).toFloat()) * (2.0 * PI).toFloat() +
                (random.nextFloat() - 0.5f) * 0.14f
            }
          }
          else -> indexRatio * (2.0 * PI).toFloat() + (random.nextFloat() - 0.5f) * 0.24f
        }

      // Consistent baseline initial speed magnitude across bursts; patterns differentiate radial layers.
      val speedScale =
        when (pattern) {
          FireworkPattern.RING -> if (allocated < (totalCount * 0.30f).toInt()) 0.52f else 1.0f
          FireworkPattern.MIXED_BURST -> if (allocated < totalCount / 3) 0.54f else 0.96f
          FireworkPattern.CHRYSANTHEMUM -> 0.58f + 0.42f * sqrt(random.nextFloat())
          FireworkPattern.PEONY -> 0.35f + 0.65f * sqrt(random.nextFloat())
          FireworkPattern.WILLOW -> 0.45f + 0.55f * random.nextFloat()
        }

      val tiltY = if (pattern == FireworkPattern.RING) 0.72f else 1.0f
      val speed = initialSpeedPx * speedScale

      p.active = true
      p.x = originX
      p.y = originY
      p.vx = cos(angleRad) * speed
      p.vy = sin(angleRad) * speed * tiltY
      p.gravityPxPerSec2 =
        baseGravity *
          when (pattern) {
            FireworkPattern.WILLOW -> 1.32f
            FireworkPattern.RING -> 0.85f
            else -> 0.94f + random.nextFloat() * 0.16f
          }
      p.dragPerSec =
        when (pattern) {
          FireworkPattern.WILLOW -> 1.85f
          FireworkPattern.RING -> 0.95f
          else -> 1.15f
        }
      p.ageSec = 0f
      p.maxLifeSec = (baseLife * (0.86f + random.nextFloat() * 0.28f)).coerceIn(0.95f, 2.55f)
      p.opacity = 1f
      p.baseRadiusPx =
        when (pattern) {
          FireworkPattern.PEONY -> (2.4f + random.nextFloat() * 1.1f) * density
          FireworkPattern.WILLOW -> (1.9f + random.nextFloat() * 0.9f) * density
          else -> (2.1f + random.nextFloat() * 0.9f) * density
        }
      p.colorArgb =
        if ((pattern == FireworkPattern.MIXED_BURST || pattern == FireworkPattern.RING) &&
          allocated < totalCount / 3
        ) {
          secondaryColor
        } else if (random.nextFloat() < 0.22f) {
          secondaryColor
        } else {
          primaryColor
        }
      p.isWillowSpark = pattern == FireworkPattern.WILLOW || pattern == FireworkPattern.CHRYSANTHEMUM
      p.twinklePhase = random.nextFloat() * (2f * PI).toFloat()
      p.resetTrail(originX, originY, trailLength)
      allocated++
    }

    burstSlot.active = true
    burstSlot.originX = originX
    burstSlot.originY = originY
    burstSlot.ageSec = 0f
    burstSlot.maxAgeSec = baseLife * 1.15f
    burstSlot.primaryColorArgb = primaryColor
    burstSlot.pattern = pattern
    totalBurstsSpawned++
    return burstSlot
  }

  private fun pickSafeRandomPosition(
    widthPx: Float,
    heightPx: Float,
    avoidCenterText: Boolean,
  ): Pair<Float, Float> {
    val minX = widthPx * 0.14f
    val maxX = widthPx * 0.86f
    val minY = heightPx * 0.12f
    val maxY = if (avoidCenterText) heightPx * 0.72f else heightPx * 0.56f
    val minSpacing = minOf(widthPx, heightPx) * 0.22f

    var bestX = minX + random.nextFloat() * (maxX - minX).coerceAtLeast(1f)
    var bestY = minY + random.nextFloat() * ((heightPx * 0.36f) - minY).coerceAtLeast(1f)
    var bestMinDist = -1f

    repeat(10) {
      val candX = minX + random.nextFloat() * (maxX - minX).coerceAtLeast(1f)
      val candY = minY + random.nextFloat() * (maxY - minY).coerceAtLeast(1f)

      // Keep major bursts out of the central headline box when full celebration typography sits there.
      if (avoidCenterText &&
        candX in (widthPx * 0.22f)..(widthPx * 0.78f) &&
        candY in (heightPx * 0.37f)..(heightPx * 0.60f)
      ) {
        return@repeat
      }

      var nearestDist = Float.MAX_VALUE
      for (b in bursts) {
        if (!b.active || b.ageSec > 0.75f) continue
        val d = hypot(candX - b.originX, candY - b.originY)
        if (d < nearestDist) nearestDist = d
      }
      for (r in rockets) {
        if (!r.active) continue
        val d = hypot(candX - r.targetX, candY - r.targetY)
        if (d < nearestDist) nearestDist = d
      }
      if (nearestDist >= minSpacing) {
        return candX to candY
      }
      if (nearestDist > bestMinDist) {
        bestMinDist = nearestDist
        bestX = candX
        bestY = candY
      }
    }

    return bestX to bestY
  }

  private fun pickWeightedPattern(): FireworkPattern {
    val entries = FireworkPattern.entries
    var totalWeight = 0f
    for (p in entries) totalWeight += p.weight
    var target = random.nextFloat() * totalWeight
    for (p in entries) {
      target -= p.weight
      if (target <= 0f) return p
    }
    return FireworkPattern.CHRYSANTHEMUM
  }

  private fun randomInRange(range: ClosedFloatingPointRange<Float>): Float {
    return range.start + random.nextFloat() * (range.endInclusive - range.start)
  }

  companion object {
    private const val MAX_STEP_DELTA_SEC = 0.05f
    private const val TRAIL_SAMPLE_INTERVAL_SEC = 0.022f
  }
}
