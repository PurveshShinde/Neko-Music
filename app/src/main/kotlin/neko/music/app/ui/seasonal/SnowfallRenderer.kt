package neko.music.app.ui.seasonal

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin
import neko.music.app.constants.CatCompanionVariant
import neko.music.app.ui.seasonal.companion.CatAppearanceCatalog
import neko.music.app.ui.seasonal.companion.NekoCompanionEngine
import neko.music.app.ui.seasonal.companion.NekoCompanionRenderer

/**
 * Shared, allocation-free Canvas renderer for falling snow particles, Light/Dark theme-aware
 * curved capsule snow/snowballs/snowmen/remnants, and the procedural cat companion.
 */
class SnowfallRenderer {

  private val engine = SnowfallEngine()
  private val catRenderer = NekoCompanionRenderer()

  private var lastDensity: Float = 0f
  private var lastWidthPx: Float = 0f
  private var lastHeightPx: Float = 0f

  private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    isDither = true
  }
  private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
  }
  private val flakeOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
  }
  private val driftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xE8F3F8FF.toInt()
  }
  private val driftCrestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
    color = 0xFFFFFFFF.toInt()
  }
  private val snowShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFCFE0F5.toInt()
  }
  private val snowLightOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    color = 0x8F6D84A3.toInt()
  }
  private val snowSpeckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFB8CDE6.toInt()
  }
  private val carryShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0x3A1E293B
  }
  private val carryRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    color = 0xAA93C5FD.toInt()
  }
  private val coalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFF232832.toInt()
  }
  private val carrotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFFF7A2F.toInt()
  }
  private val scarfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFE5485A.toInt()
  }
  private val hatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFF282D38.toInt()
  }

  private val driftPath = Path()
  private val crestPath = Path()
  private val remnantPath = Path()
  private val nosePath = Path()
  private val shadowRect = RectF()

  private var capsuleManager: CapsuleSnowManager? = null
  private var catEngine: NekoCompanionEngine? = null
  private var config: SnowfallConfig = SnowfallConfig()
  private var catVariant: CatCompanionVariant = CatCompanionVariant.NONE
  private var isDarkTheme: Boolean = true
  private var capsulesVisible: Boolean = true

  fun attachCapsuleManager(manager: CapsuleSnowManager?) {
    capsuleManager = manager
  }

  fun attachCatEngine(engine: NekoCompanionEngine?) {
    catEngine = engine
  }

  fun syncDimensions(widthPx: Float, heightPx: Float, density: Float) {
    if (widthPx <= 0f || heightPx <= 0f || density <= 0f) return
    ensureDensity(density)
    val sizeChanged = widthPx != lastWidthPx || heightPx != lastHeightPx
    lastWidthPx = widthPx
    lastHeightPx = heightPx
    if (config.enabled && (sizeChanged || engine.particles.isEmpty())) {
      engine.syncDimensionsAndConfig(widthPx, heightPx, density, config)
    }
  }

  fun applyState(state: SnowfallState, density: Float) {
    ensureDensity(density)
    val configChanged = config != state.config
    config = state.config
    catVariant = state.catVariant
    isDarkTheme = state.isDarkTheme
    capsulesVisible = state.isCapsulesVisible

    if (!config.enabled) {
      engine.reset()
      if (catVariant == CatCompanionVariant.NONE) {
        capsuleManager?.clearAll()
      }
    }

    if (capsulesVisible && (config.enabled || catVariant != CatCompanionVariant.NONE)) {
      capsuleManager?.updateCapsules(state.capsules, density)
    }

    if (config.enabled && lastWidthPx > 0f && lastHeightPx > 0f && (configChanged || engine.particles.isEmpty())) {
      engine.syncDimensionsAndConfig(lastWidthPx, lastHeightPx, density, config)
    }
  }

  fun step(dtSeconds: Float, widthPx: Float, heightPx: Float, density: Float) {
    val activeSnow = config.enabled
    val activeCat = catVariant != CatCompanionVariant.NONE && catEngine != null
    if ((!activeSnow && !activeCat) || widthPx <= 0f || heightPx <= 0f) return

    syncDimensions(widthPx, heightPx, density)
    val manager = if (capsulesVisible) capsuleManager else null

    if (activeSnow) {
      engine.step(
        dtSeconds = dtSeconds,
        widthPx = widthPx,
        heightPx = heightPx,
        rawConfig = config,
        capsuleManager = manager,
        density = density,
      )
      if (activeCat && manager != null && engine.particles.isNotEmpty()) {
        // Sample one flake per frame lightly so cat occasionally looks at nearby falling snow
        val sample = engine.particles[(dtSeconds * 1000f).toInt().mod(engine.particles.size)]
        catEngine?.onSnowflakeNearby(sample, manager)
      }
    } else if (manager != null) {
      manager.step(dtSeconds, density)
    }

    if (activeCat && manager != null && capsulesVisible) {
      catEngine?.step(dtSeconds, manager, density)
    }
  }

  fun draw(canvas: Canvas, widthPx: Float, heightPx: Float, density: Float) {
    val activeSnow = config.enabled
    val activeCat = catVariant != CatCompanionVariant.NONE && catEngine != null
    if ((!activeSnow && !activeCat) || widthPx <= 0f || heightPx <= 0f) return

    syncDimensions(widthPx, heightPx, density)
    if (activeSnow) {
      drawFallingSnowflakes(canvas)
    }
    if (capsulesVisible) {
      if (activeSnow || (capsuleManager?.drifts?.values?.any { it.hasAnyInteractiveSnow() } == true)) {
        drawCapsuleSnowLayers(canvas, density)
      }
      if (activeCat) {
        drawCompanionLayer(canvas, density)
      }
    }
  }

  fun reset() {
    engine.reset()
  }

  private fun ensureDensity(density: Float) {
    if (density <= 0f || density == lastDensity) return
    lastDensity = density
    driftCrestPaint.strokeWidth = 0.9f * density
    snowLightOutlinePaint.strokeWidth = 0.95f * density
    flakeOutlinePaint.strokeWidth = 0.7f * density
    carryRingPaint.strokeWidth = 1.4f * density
  }

  private fun drawFallingSnowflakes(canvas: Canvas) {
    val particles = engine.particles
    val opacityScale = config.particleOpacity
    // On Light Theme, tint snowflakes cool ice-blue with a delicate rim so they stay visible.
    val lightMode = !isDarkTheme
    for (i in 0 until particles.size) {
      val flake = particles[i]
      val baseAlpha = (flake.opacity * opacityScale * 255f).toInt().coerceIn(8, 255)
      val rgb = if (lightMode) 0xD2E4F8 else (flake.colorRgb and 0x00FFFFFF)

      if (flake.layer != SnowflakeLayer.SMALL) {
        val haloAlpha = (baseAlpha * (if (lightMode) 0.30f else 0.22f)).toInt().coerceAtLeast(4)
        haloPaint.color = (haloAlpha shl 24) or (if (lightMode) 0x7A96B8 else rgb)
        canvas.drawCircle(flake.x, flake.y, flake.radiusPx * 1.45f, haloPaint)
      }

      corePaint.color = (baseAlpha shl 24) or rgb
      canvas.drawCircle(flake.x, flake.y, flake.radiusPx, corePaint)

      if (lightMode && flake.radiusPx >= 2.0f) {
        val rimAlpha = (baseAlpha * 0.55f).toInt().coerceIn(10, 145)
        flakeOutlinePaint.color = (rimAlpha shl 24) or 0x6F8BAE
        canvas.drawCircle(flake.x, flake.y, flake.radiusPx, flakeOutlinePaint)
      }
    }
  }

  private fun drawCapsuleSnowLayers(canvas: Canvas, density: Float) {
    val manager = capsuleManager ?: return
    val drifts = manager.drifts
    if (drifts.isEmpty()) return

    // Deepen snow shadow slightly on Light Theme so white snow stays distinct against white surfaces.
    snowShadePaint.color = if (isDarkTheme) 0xFFCFE0F5.toInt() else 0xFFB0C6E2.toInt()
    driftPaint.color = if (isDarkTheme) 0xE8F3F8FF.toInt() else 0xF5EBF3FC.toInt()

    for (drift in drifts.values) {
      drawCapsuleDrift(canvas, drift, density)
      drawSnowRemnants(canvas, drift, density)
      drawCapsuleSnowballs(canvas, manager, drift, density)
      drawCapsuleSnowmen(canvas, drift, density)
    }
  }

  private fun drawCapsuleDrift(canvas: Canvas, drift: CapsuleSnowDrift, density: Float) {
    val bins = drift.bins
    if (bins.isEmpty()) return

    val minVisibleBinPx = 0.28f * density
    val overlapPx = 0.45f * density
    var idx = 0

    while (idx < bins.size) {
      while (idx < bins.size && bins[idx] < minVisibleBinPx) {
        idx++
      }
      if (idx >= bins.size) break

      val startIdx = idx
      while (idx < bins.size && bins[idx] >= minVisibleBinPx) {
        idx++
      }
      val endIdx = idx - 1

      val anchorLeftIdx = (startIdx - 1).coerceAtLeast(0)
      val anchorRightIdx = (endIdx + 1).coerceAtMost(bins.lastIndex)

      val leftAnchorX = drift.xForIndex(anchorLeftIdx)
      val leftAnchorBaseY = drift.surfaceYAtX(leftAnchorX) + overlapPx
      val rightAnchorX = drift.xForIndex(anchorRightIdx)
      val rightAnchorBaseY = drift.surfaceYAtX(rightAnchorX) + overlapPx

      driftPath.reset()
      crestPath.reset()

      val startSurfaceY = drift.surfaceYAtX(leftAnchorX)
      driftPath.moveTo(leftAnchorX, leftAnchorBaseY)
      driftPath.lineTo(leftAnchorX, startSurfaceY)
      crestPath.moveTo(leftAnchorX, startSurfaceY)

      var prevX = leftAnchorX
      var prevY = startSurfaceY
      var peakDepthPx = 0f

      for (k in startIdx..endIdx) {
        val x = drift.xForIndex(k)
        val depth = bins[k]
        if (depth > peakDepthPx) peakDepthPx = depth
        val y = drift.surfaceYAtX(x) - depth
        val midX = (prevX + x) * 0.5f
        val midY = (prevY + y) * 0.5f
        driftPath.quadTo(prevX, prevY, midX, midY)
        crestPath.quadTo(prevX, prevY, midX, midY)
        prevX = x
        prevY = y
      }

      val endCrestY = drift.surfaceYAtX(rightAnchorX)
      val midEndX = (prevX + rightAnchorX) * 0.5f
      val midEndY = (prevY + endCrestY) * 0.5f
      driftPath.quadTo(prevX, prevY, midEndX, midEndY)
      driftPath.lineTo(rightAnchorX, endCrestY)
      crestPath.quadTo(prevX, prevY, midEndX, midEndY)
      crestPath.lineTo(rightAnchorX, endCrestY)

      driftPath.lineTo(rightAnchorX, rightAnchorBaseY)
      for (k in endIdx downTo startIdx) {
        val bx = drift.xForIndex(k)
        val by = drift.surfaceYAtX(bx) + overlapPx
        driftPath.lineTo(bx, by)
      }
      driftPath.lineTo(leftAnchorX, leftAnchorBaseY)
      driftPath.close()

      val fillIntensity = (peakDepthPx / (1.4f * density)).coerceIn(0f, 1f)
      if (fillIntensity <= 0.02f) continue

      driftPaint.alpha = ((if (isDarkTheme) 232 else 245) * fillIntensity).toInt().coerceIn(0, 245)
      canvas.drawPath(driftPath, driftPaint)

      if (!isDarkTheme) {
        snowLightOutlinePaint.alpha = (150f * fillIntensity).toInt().coerceIn(0, 150)
        canvas.drawPath(crestPath, snowLightOutlinePaint)
      } else {
        val crestAlpha = ((peakDepthPx / (2.4f * density)).coerceIn(0f, 1f) * 210f).toInt()
        if (crestAlpha > 12) {
          driftCrestPaint.alpha = crestAlpha
          canvas.drawPath(crestPath, driftCrestPaint)
        }
      }
    }
  }

  private fun drawSnowRemnants(canvas: Canvas, drift: CapsuleSnowDrift, density: Float) {
    val piles = drift.remnants
    if (piles.isEmpty()) return

    val lumpShadeAlpha = if (isDarkTheme) 220 else 240
    for (i in 0 until piles.size) {
      val pile = piles[i]
      val lifeFade = (pile.remainingLifetimeSec / 5f).coerceIn(0f, 1f)
      if (lifeFade <= 0.05f) continue

      val cx = drift.xForRatio(pile.xRatio)
      val baseY = drift.surfaceYAtX(cx) + 0.5f * density
      val halfW = pile.widthPx * 0.5f
      val h = pile.heightPx * (0.4f + 0.6f * lifeFade)

      remnantPath.reset()
      remnantPath.moveTo(cx - halfW, baseY)
      remnantPath.quadTo(cx - halfW * 0.48f, baseY - h * 1.15f, cx - halfW * 0.10f, baseY - h * 0.72f)
      remnantPath.quadTo(cx + halfW * 0.25f, baseY - h * 1.35f, cx + halfW * 0.58f, baseY - h * 0.60f)
      remnantPath.quadTo(cx + halfW * 0.85f, baseY - h * 0.20f, cx + halfW, baseY)
      remnantPath.close()

      driftPaint.alpha = (lumpShadeAlpha * lifeFade).toInt().coerceIn(0, 245)
      canvas.drawPath(remnantPath, driftPaint)
      if (!isDarkTheme) {
        snowLightOutlinePaint.alpha = (165 * lifeFade).toInt().coerceIn(0, 165)
        canvas.drawPath(remnantPath, snowLightOutlinePaint)
      }

      if (pile.hasCarrot) {
        // Knocked-over miniature carrot nose left on top of the ruined pile
        canvas.save()
        canvas.translate(cx + halfW * 0.18f, baseY - h * 0.62f)
        canvas.rotate(pile.carrotAngleDeg)
        carrotPaint.alpha = (255 * lifeFade).toInt().coerceIn(0, 255)
        nosePath.reset()
        nosePath.moveTo(-3.2f * density, -1.4f * density)
        nosePath.lineTo(4.2f * density, 0f)
        nosePath.lineTo(-3.2f * density, 1.4f * density)
        nosePath.close()
        canvas.drawPath(nosePath, carrotPaint)
        canvas.restore()
        carrotPaint.alpha = 255
      }
    }
  }

  private fun drawCapsuleSnowballs(
    canvas: Canvas,
    manager: CapsuleSnowManager,
    drift: CapsuleSnowDrift,
    density: Float,
  ) {
    val balls = drift.snowballs
    for (i in 0 until balls.size) {
      val ball = balls[i]
      val (cx, cy) = manager.snowballCenter(drift, ball)
      val surfaceY = drift.surfaceYAtX(cx)
      val r = ball.radiusPx

      if (ball.isCarried) {
        val heightFactor = (1f - (-ball.yOffsetPx / (64f * density)).coerceIn(0f, 0.55f))
        val shadowRx = r * 0.85f * heightFactor
        val shadowRy = 2.0f * density * heightFactor
        shadowRect.set(
          cx - shadowRx,
          surfaceY - shadowRy * 0.5f,
          cx + shadowRx,
          surfaceY + shadowRy * 0.5f,
        )
        canvas.drawOval(shadowRect, carryShadowPaint)
      }

      drawSnowSphere(canvas, cx, cy, r, density)

      val speckX = cx + cos(ball.rollAngleRad) * (r * 0.42f)
      val speckY = cy + sin(ball.rollAngleRad) * (r * 0.42f)
      canvas.drawCircle(speckX, speckY, (r * 0.14f).coerceAtLeast(1.1f * density), snowSpeckPaint)

      if (ball.isCarried) {
        canvas.drawCircle(cx, cy, r + 1.8f * density, carryRingPaint)
      }
    }
  }

  private fun drawCapsuleSnowmen(canvas: Canvas, drift: CapsuleSnowDrift, density: Float) {
    val men = drift.snowmen
    for (i in 0 until men.size) {
      val man = men[i]
      val cx = drift.xForRatio(man.xRatio)
      val baseR = man.baseRadiusPx
      val hopY = man.hopOffsetPx
      val swayX = sin(man.swayPhaseRad) * (0.9f * density)

      val baseCy = drift.surfaceYAtX(cx) - baseR * 0.68f - hopY
      drawSnowSphere(canvas, cx, baseCy, baseR, density)

      if (man.stage <= 2) {
        val headR = baseR * 0.72f
        val headCy = baseCy - baseR * 0.82f - headR * 0.62f
        val headCx = cx + swayX
        drawSnowSphere(canvas, headCx, headCy, headR, density)
        drawSnowmanFace(canvas, headCx, headCy, headR, density)
      } else {
        val torsoR = baseR * 0.76f
        val torsoCy = baseCy - baseR * 0.78f - torsoR * 0.58f
        val torsoCx = cx + swayX * 0.5f
        drawSnowSphere(canvas, torsoCx, torsoCy, torsoR, density)

        val btnR = (torsoR * 0.14f).coerceAtLeast(1.1f * density)
        canvas.drawCircle(torsoCx, torsoCy - torsoR * 0.18f, btnR, coalPaint)
        canvas.drawCircle(torsoCx, torsoCy + torsoR * 0.24f, btnR, coalPaint)

        val headR = baseR * 0.58f
        val headCy = torsoCy - torsoR * 0.74f - headR * 0.58f
        val headCx = cx + swayX
        drawSnowSphere(canvas, headCx, headCy, headR, density)

        val neckY = (torsoCy - torsoR * 0.76f + headCy + headR * 0.74f) * 0.5f
        canvas.drawRoundRect(
          headCx - headR * 0.9f,
          neckY - 1.4f * density,
          headCx + headR * 0.9f,
          neckY + 1.5f * density,
          1.5f * density,
          1.5f * density,
          scarfPaint,
        )
        canvas.drawRoundRect(
          headCx + headR * 0.25f,
          neckY,
          headCx + headR * 0.62f,
          neckY + torsoR * 0.78f,
          1.2f * density,
          1.2f * density,
          scarfPaint,
        )

        drawSnowmanFace(canvas, headCx, headCy, headR, density)
        drawSnowmanHat(canvas, headCx, headCy - headR * 0.86f, headR, density)
      }
    }
  }

  private fun drawSnowSphere(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    radius: Float,
    density: Float,
  ) {
    canvas.drawCircle(cx, cy + 0.7f * density, radius, snowShadePaint)
    corePaint.color = if (isDarkTheme) 0xFFFFFFFF.toInt() else 0xFFF7FBFF.toInt()
    canvas.drawCircle(cx, cy, radius * 0.95f, corePaint)
    if (!isDarkTheme) {
      snowLightOutlinePaint.alpha = 155
      canvas.drawCircle(cx, cy, radius * 0.97f, snowLightOutlinePaint)
    }
  }

  private fun drawSnowmanFace(
    canvas: Canvas,
    headCx: Float,
    headCy: Float,
    headR: Float,
    density: Float,
  ) {
    val eyeR = (headR * 0.15f).coerceAtLeast(1.0f * density)
    val eyeY = headCy - headR * 0.18f
    canvas.drawCircle(headCx - headR * 0.30f, eyeY, eyeR, coalPaint)
    canvas.drawCircle(headCx + headR * 0.30f, eyeY, eyeR, coalPaint)

    nosePath.reset()
    nosePath.moveTo(headCx, headCy + headR * 0.02f)
    nosePath.lineTo(headCx + headR * 0.62f, headCy + headR * 0.14f)
    nosePath.lineTo(headCx, headCy + headR * 0.26f)
    nosePath.close()
    canvas.drawPath(nosePath, carrotPaint)
  }

  private fun drawSnowmanHat(
    canvas: Canvas,
    cx: Float,
    brimY: Float,
    headR: Float,
    density: Float,
  ) {
    val brimHalfW = headR * 1.05f
    val brimH = 1.6f * density
    canvas.drawRoundRect(
      cx - brimHalfW,
      brimY - brimH * 0.5f,
      cx + brimHalfW,
      brimY + brimH * 0.5f,
      brimH * 0.5f,
      brimH * 0.5f,
      hatPaint,
    )
    val crownHalfW = headR * 0.66f
    val crownH = headR * 0.85f
    canvas.drawRoundRect(
      cx - crownHalfW,
      brimY - crownH,
      cx + crownHalfW,
      brimY,
      1.2f * density,
      1.2f * density,
      hatPaint,
    )
    canvas.drawRect(
      cx - crownHalfW,
      brimY - brimH * 1.45f,
      cx + crownHalfW,
      brimY - brimH * 0.35f,
      scarfPaint,
    )
  }

  private fun drawCompanionLayer(canvas: Canvas, density: Float) {
    val engineRef = catEngine ?: return
    val manager = capsuleManager ?: return
    val spec = CatAppearanceCatalog.forVariant(catVariant) ?: return

    catRenderer.drawBurstParticles(canvas, engineRef.burstParticles, isDarkTheme)

    val anchor = engineRef.currentAnchorPx(manager) ?: return
    catRenderer.drawCat(
      canvas = canvas,
      spec = spec,
      pose = engineRef.pose,
      anchorX = anchor.first,
      anchorY = anchor.second + 0.5f * density,
      unitPx = NekoCompanionEngine.CAT_BASE_HEIGHT_DP * density,
      isDarkTheme = isDarkTheme,
    )
  }
}
