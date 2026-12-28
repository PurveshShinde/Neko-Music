package neko.music.app.ui.seasonal.companion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared, allocation-free procedural 2D Android Canvas renderer for all four cat characters
 * (Orange Tabby, Luna, Black Tuxedo, Grey Cat).
 *
 * Uses a single unified skeletal rig (~36-40dp tall) with expressive sculpted curves, layered depth,
 * and Light + Pure Black AMOLED readability outlines.
 */
class NekoCompanionRenderer {

  private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0x36000000
  }
  private val coatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val markingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val earInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val eyeWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFF8FAFC.toInt()
  }
  private val irisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFF141821.toInt()
  }
  private val catchlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.FILL
    color = 0xFFFFFFFF.toInt()
  }
  private val lidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val nosePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
  }
  private val whiskerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val padPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val burstPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }

  private val tailPath = Path()
  private val legPath = Path()
  private val torsoPath = Path()
  private val bibPath = Path()
  private val earPath = Path()
  private val earInnerPath = Path()
  private val headPath = Path()
  private val stripePath = Path()
  private val mouthPath = Path()
  private val workRect = RectF()

  fun drawCat(
    canvas: Canvas,
    spec: CatAppearanceSpec,
    pose: CatPose,
    anchorX: Float,
    anchorY: Float,
    unitPx: Float,
    isDarkTheme: Boolean,
  ) {
    // unitPx ~= NekoCompanionEngine.CAT_BASE_HEIGHT_DP * density (defaults ~36dp)
    val u = unitPx
    val dir = if (pose.facingDir >= 0f) 1f else -1f
    val fluff = spec.fluffiness

    val outlineColor = if (isDarkTheme) spec.outlineDarkThemeColor else spec.outlineLightThemeColor
    coatPaint.color = spec.coatColor
    shadePaint.color = spec.coatShadeColor
    secondaryPaint.color = spec.secondaryCoatColor
    markingPaint.color = spec.markingColor
    outlinePaint.color = outlineColor
    outlinePaint.strokeWidth = (0.026f * u).coerceAtLeast(1.1f)
    earInnerPaint.color = spec.earInnerColor
    irisPaint.color = spec.eyeIrisColor
    nosePaint.color = spec.noseColor
    padPaint.color = spec.pawPadColor
    mouthPaint.color = if (isDarkTheme) 0xFF1D222B.toInt() else 0xFF2B313D.toInt()
    mouthPaint.strokeWidth = (0.024f * u).coerceAtLeast(1.0f)
    lidPaint.color = outlineColor
    lidPaint.strokeWidth = (0.032f * u).coerceAtLeast(1.3f)
    whiskerPaint.color =
      if (isDarkTheme) 0xBBEEF2F8.toInt() else 0xAA475569.toInt()
    whiskerPaint.strokeWidth = (0.017f * u).coerceAtLeast(0.85f)

    // 1. Soft ground shadow directly on the capsule top contour.
    val hopScale = (1f + pose.celebrationHopY * 1.4f).coerceIn(0.65f, 1.05f)
    val shadowW = u * 0.44f * hopScale * fluff
    val shadowH = u * 0.055f * hopScale
    workRect.set(anchorX - shadowW, anchorY - shadowH, anchorX + shadowW, anchorY + shadowH)
    canvas.drawOval(workRect, shadowPaint)

    val rootY = anchorY + (pose.bodyBobNormY + pose.celebrationHopY) * u

    canvas.save()
    canvas.translate(anchorX, rootY)
    canvas.rotate(Math.toDegrees(pose.bodyPitchRad.toDouble()).toFloat())
    canvas.scale(dir, 1f)

    val sit = pose.sitBlend
    val stride = pose.strideAmplitude

    // Core anatomical coordinates in local +X facing space.
    val hipX = -0.22f * u
    val hipY = (-0.30f + sit * 0.09f) * u
    val shoulderX = (0.20f - sit * 0.08f) * u
    val shoulderY = (-0.34f - sit * 0.05f) * u

    // 2. Tail (drawn behind body) with curved follow-through + optional white dip / stripes.
    drawTail(canvas, spec, pose, hipX, hipY, u, fluff, outlineColor, isDarkTheme)

    // 3. Far-side legs (depth shaded slightly)
    val legLength = (0.31f - sit * 0.12f) * u
    val rearFarSwing = sin(pose.walkCycleRad + PI.toFloat()) * 0.14f * stride * u
    val frontFarSwing = sin(pose.walkCycleRad) * 0.15f * stride * u
    drawLeg(
      canvas,
      hipX - 0.02f * u,
      hipY,
      rearFarSwing,
      legLength,
      thickness = 0.095f * u * fluff,
      paint = shadePaint,
      outlinePaint = outlinePaint,
      sockPaint = if (spec.hasTuxedoBibAndSocks) secondaryPaint else null,
    )
    drawLeg(
      canvas,
      shoulderX - 0.02f * u,
      shoulderY + 0.04f * u,
      frontFarSwing,
      legLength,
      thickness = 0.09f * u * fluff,
      paint = shadePaint,
      outlinePaint = outlinePaint,
      sockPaint = if (spec.hasTuxedoBibAndSocks) secondaryPaint else null,
    )

    // 4. Sculpted Torso (with sit-tuck curve, breathing scale, stripes/bib details)
    drawTorso(canvas, spec, pose, hipX, hipY, shoulderX, shoulderY, u, fluff)

    // 5. Near-side Rear Leg (folds neatly during sit!)
    val rearNearSwing = sin(pose.walkCycleRad) * 0.15f * stride * u
    if (sit > 0.45f) {
      val haunchR = 0.135f * u * fluff
      workRect.set(hipX - haunchR * 0.8f, -haunchR * 1.45f, hipX + haunchR * 1.05f, 0f)
      canvas.drawOval(workRect, coatPaint)
      canvas.drawOval(workRect, outlinePaint)
    } else {
      drawLeg(
        canvas,
        hipX + 0.03f * u,
        hipY + 0.01f * u,
        rearNearSwing,
        legLength,
        thickness = 0.10f * u * fluff,
        paint = coatPaint,
        outlinePaint = outlinePaint,
        sockPaint = if (spec.hasTuxedoBibAndSocks) secondaryPaint else null,
      )
    }

    // 6. Near-side Front Leg / Animated Swipe & Paw-Clean Arm
    drawFrontActionPaw(canvas, spec, pose, shoulderX, shoulderY, legLength, u, fluff)

    // 7. Expressive Head (tilts, turns in 2.5D, blinks, tracks pupils, flares ears/whiskers)
    drawHead(canvas, spec, pose, shoulderX, shoulderY, u, fluff, isDarkTheme)

    canvas.restore()

    // 8. Innocent sweat/curiosity sparkle glyph above head when active
    if (pose.innocentAccentAlpha > 0.05f) {
      accentPaint.color =
        ((pose.innocentAccentAlpha * 220f).toInt().coerceIn(0, 220) shl 24) or 0x60A5FA
      accentPaint.strokeWidth = 0.03f * u
      val gx = anchorX + dir * u * 0.34f
      val gy = rootY - u * 0.96f
      canvas.drawLine(gx, gy, gx + dir * u * 0.05f, gy - u * 0.08f, accentPaint)
      canvas.drawLine(gx + dir * u * 0.08f, gy + u * 0.03f, gx + dir * u * 0.15f, gy - u * 0.02f, accentPaint)
    }
  }

  fun drawBurstParticles(
    canvas: Canvas,
    particles: Array<SnowBurstParticle>,
    isDarkTheme: Boolean,
  ) {
    val rgb = if (isDarkTheme) 0xF1F7FF else 0xA8C1DF
    for (p in particles) {
      if (!p.active) continue
      val a = (p.alpha * 240f).toInt().coerceIn(0, 240)
      burstPaint.color = (a shl 24) or rgb
      canvas.drawCircle(p.x, p.y, p.radiusPx, burstPaint)
    }
  }

  private fun drawTail(
    canvas: Canvas,
    spec: CatAppearanceSpec,
    pose: CatPose,
    hipX: Float,
    hipY: Float,
    u: Float,
    fluff: Float,
    outlineColor: Int,
    isDarkTheme: Boolean,
  ) {
    val tailBaseX = hipX - 0.10f * u
    val tailBaseY = hipY - 0.02f * u
    val wag = sin(pose.tailWavePhase) * pose.tailWagAmp * pose.tailAmpMultiplier + pose.tailSpringOffset
    val lift = (pose.tailLift + pose.tailLiftBias).coerceIn(-0.45f, 1.05f)

    val c1x = tailBaseX - (0.16f + abs(wag) * 0.06f) * u
    val c1y = tailBaseY - (0.10f + lift * 0.18f) * u
    val c2x = tailBaseX - (0.28f - wag * 0.10f) * u
    val c2y = tailBaseY - (0.26f + lift * 0.28f) * u
    val tipX = tailBaseX - (0.20f - wag * 0.18f) * u
    val tipY = tailBaseY - (0.42f + lift * 0.24f) * u

    tailPath.reset()
    tailPath.moveTo(tailBaseX, tailBaseY)
    tailPath.cubicTo(c1x, c1y, c2x, c2y, tipX, tipY)

    val baseWidth = 0.095f * u * (if (spec.fluffiness > 1.2f) 1.48f else fluff)
    tailPaint.strokeWidth = baseWidth + outlinePaint.strokeWidth * 1.8f
    tailPaint.color = outlineColor
    canvas.drawPath(tailPath, tailPaint)

    tailPaint.strokeWidth = baseWidth
    tailPaint.color = spec.coatColor
    canvas.drawPath(tailPath, tailPaint)

    if (spec.hasTabbyStripes) {
      markingPaint.strokeWidth = baseWidth * 0.28f
      val mx1 = (tailBaseX + c1x) * 0.5f
      val my1 = (tailBaseY + c1y) * 0.5f
      val mx2 = (c2x + tipX) * 0.5f
      val my2 = (c2y + tipY) * 0.5f
      canvas.drawLine(mx1 - 0.02f * u, my1, mx1 + 0.02f * u, my1 - 0.02f * u, markingPaint)
      canvas.drawLine(mx2 - 0.02f * u, my2, mx2 + 0.02f * u, my2 - 0.02f * u, markingPaint)
    }

    if (spec.hasWhiteTailTip) {
      secondaryPaint.color = spec.secondaryCoatColor
      canvas.drawCircle(tipX, tipY, baseWidth * 0.48f, secondaryPaint)
    } else if (spec.fluffiness > 1.2f) {
      // Luna's soft cloud-like tail plume
      canvas.drawCircle(c2x, c2y, baseWidth * 0.46f, coatPaint)
      canvas.drawCircle(tipX, tipY, baseWidth * 0.52f, coatPaint)
    }
    if (isDarkTheme && spec.variant.storageValue == "black_tuxedo") {
      // Keep crisp edge contrast on Tuxedo tail
      tailPaint.strokeWidth = 0.014f * u
      tailPaint.color = outlineColor
    }
  }

  private fun drawLeg(
    canvas: Canvas,
    topX: Float,
    topY: Float,
    footDeltaX: Float,
    legLen: Float,
    thickness: Float,
    paint: Paint,
    outlinePaint: Paint,
    sockPaint: Paint?,
  ) {
    val footX = topX + footDeltaX
    val footY = topY + legLen
    val kneeX = (topX + footX) * 0.5f + footDeltaX * 0.15f
    val kneeY = topY + legLen * 0.52f

    legPath.reset()
    legPath.moveTo(topX, topY)
    legPath.quadTo(kneeX, kneeY, footX, footY - thickness * 0.35f)

    // Use a thick rounded stroke cleanly capped at the paw
    val savedCap = outlinePaint.strokeCap
    val savedW = outlinePaint.strokeWidth
    outlinePaint.strokeCap = Paint.Cap.ROUND
    outlinePaint.strokeWidth = thickness + savedW * 2f
    canvas.drawPath(legPath, outlinePaint)

    val savedStyle = paint.style
    val savedPaintW = paint.strokeWidth
    val savedPaintCap = paint.strokeCap
    paint.style = Paint.Style.STROKE
    paint.strokeCap = Paint.Cap.ROUND
    paint.strokeWidth = thickness
    canvas.drawPath(legPath, paint)

    paint.style = savedStyle
    paint.strokeWidth = savedPaintW
    paint.strokeCap = savedPaintCap
    outlinePaint.strokeWidth = savedW
    outlinePaint.strokeCap = savedCap

    // Little rounded paw oval
    val pawPaint = sockPaint ?: paint
    workRect.set(
      footX - thickness * 0.56f,
      footY - thickness * 0.72f,
      footX + thickness * 0.76f,
      footY + thickness * 0.04f,
    )
    canvas.drawOval(workRect, pawPaint)
    canvas.drawOval(workRect, outlinePaint)
  }

  private fun drawFrontActionPaw(
    canvas: Canvas,
    spec: CatAppearanceSpec,
    pose: CatPose,
    shoulderX: Float,
    shoulderY: Float,
    legLen: Float,
    u: Float,
    fluff: Float,
  ) {
    val thickness = 0.098f * u * fluff
    val pawPaint = if (spec.hasTuxedoBibAndSocks) secondaryPaint else coatPaint

    if (abs(pose.swipeArmAngleRad) > 0.08f || pose.pawInspectBlend > 0.08f) {
      val armAngle =
        if (pose.pawInspectBlend > pose.swipeReachNorm) {
          -0.68f + sin(pose.pawCleanPhase * 8.5f) * 0.14f
        } else {
          pose.swipeArmAngleRad
        }
      val reach = (legLen * (0.95f + pose.swipeReachNorm * 0.25f))
      val pawTipX = shoulderX + 0.08f * u + sin(-armAngle) * reach + reach * 0.55f * (1f - abs(armAngle) / 1.6f)
      val pawTipY = shoulderY + cos(armAngle) * reach * 0.65f - maxOf(0f, -armAngle) * 0.08f * u

      legPath.reset()
      legPath.moveTo(shoulderX, shoulderY + 0.02f * u)
      legPath.quadTo(
        (shoulderX + pawTipX) * 0.5f,
        (shoulderY + pawTipY) * 0.5f - 0.04f * u,
        pawTipX,
        pawTipY,
      )
      val savedW = outlinePaint.strokeWidth
      val savedCap = outlinePaint.strokeCap
      outlinePaint.strokeCap = Paint.Cap.ROUND
      outlinePaint.strokeWidth = thickness + savedW * 2f
      canvas.drawPath(legPath, outlinePaint)

      tailPaint.strokeWidth = thickness
      tailPaint.color = spec.coatColor
      canvas.drawPath(legPath, tailPaint)
      outlinePaint.strokeWidth = savedW
      outlinePaint.strokeCap = savedCap

      workRect.set(
        pawTipX - thickness * 0.62f,
        pawTipY - thickness * 0.55f,
        pawTipX + thickness * 0.68f,
        pawTipY + thickness * 0.55f,
      )
      canvas.drawOval(workRect, pawPaint)
      canvas.drawOval(workRect, outlinePaint)
      // Tiny pink paw beans visible when raised!
      canvas.drawCircle(pawTipX + thickness * 0.12f, pawTipY, thickness * 0.22f, padPaint)
    } else {
      val frontNearSwing = sin(pose.walkCycleRad + PI.toFloat()) * 0.16f * pose.strideAmplitude * u
      drawLeg(
        canvas,
        shoulderX + 0.04f * u,
        shoulderY + 0.01f * u,
        frontNearSwing,
        legLen,
        thickness = thickness,
        paint = coatPaint,
        outlinePaint = outlinePaint,
        sockPaint = if (spec.hasTuxedoBibAndSocks) secondaryPaint else null,
      )
    }
  }

  private fun drawTorso(
    canvas: Canvas,
    spec: CatAppearanceSpec,
    pose: CatPose,
    hipX: Float,
    hipY: Float,
    shoulderX: Float,
    shoulderY: Float,
    u: Float,
    fluff: Float,
  ) {
    val breathe = pose.breatheScale
    val rxTop = 0.175f * u * fluff * breathe
    val rxBottom = 0.185f * u * fluff * breathe
    val midX = (hipX + shoulderX) * 0.5f
    val midY = (hipY + shoulderY) * 0.5f

    torsoPath.reset()
    torsoPath.moveTo(hipX - 0.12f * u, hipY - 0.02f * u)
    torsoPath.cubicTo(
      hipX - 0.05f * u,
      hipY - rxTop * 1.15f,
      shoulderX - 0.04f * u,
      shoulderY - rxTop * 1.05f,
      shoulderX + 0.11f * u,
      shoulderY + 0.02f * u,
    )
    torsoPath.cubicTo(
      shoulderX + 0.14f * u,
      shoulderY + rxBottom * 0.95f,
      midX,
      midY + rxBottom * 1.15f,
      hipX - 0.08f * u,
      hipY + rxBottom * 0.72f,
    )
    torsoPath.close()

    canvas.drawPath(torsoPath, coatPaint)

    // Soft belly / undercoat highlight or Tuxedo white chest bib
    if (spec.hasTuxedoBibAndSocks) {
      bibPath.reset()
      bibPath.moveTo(shoulderX - 0.02f * u, shoulderY - 0.06f * u)
      bibPath.lineTo(shoulderX + 0.14f * u, shoulderY - 0.02f * u)
      bibPath.quadTo(shoulderX + 0.13f * u, shoulderY + 0.17f * u, shoulderX + 0.02f * u, shoulderY + 0.14f * u)
      bibPath.close()
      canvas.drawPath(bibPath, secondaryPaint)
    } else {
      workRect.set(
        midX - 0.14f * u,
        midY + 0.02f * u,
        shoulderX + 0.10f * u,
        midY + 0.17f * u * breathe,
      )
      canvas.drawOval(workRect, secondaryPaint)
    }

    // Back dorsal tabby stripes on Orange Tabby and Grey Cat
    if (spec.hasTabbyStripes) {
      markingPaint.strokeWidth = 0.042f * u
      for (i in 0..2) {
        val sx = midX - 0.11f * u + i * 0.095f * u
        val syTop = midY - 0.14f * u
        stripePath.reset()
        stripePath.moveTo(sx, syTop)
        stripePath.quadTo(sx + 0.02f * u, syTop + 0.08f * u, sx - 0.01f * u, syTop + 0.13f * u)
        canvas.drawPath(stripePath, markingPaint)
      }
    }

    canvas.drawPath(torsoPath, outlinePaint)
  }

  private fun drawHead(
    canvas: Canvas,
    spec: CatAppearanceSpec,
    pose: CatPose,
    shoulderX: Float,
    shoulderY: Float,
    u: Float,
    fluff: Float,
    isDarkTheme: Boolean,
  ) {
    val headX = shoulderX + (0.09f + pose.headOffsetNormX) * u
    val headY = shoulderY - (0.20f - pose.headOffsetNormY) * u
    val headRx = 0.235f * u * (if (spec.fluffiness > 1.2f) 1.12f else fluff * 1.02f)
    val headRy = 0.205f * u * (if (spec.fluffiness > 1.2f) 1.08f else 1.0f)

    // 2.5D head turn shifts facial features horizontally without breaking silhouette symmetry.
    val faceShiftX = (pose.headTurn * 0.075f) * u

    canvas.save()
    canvas.translate(headX, headY)
    canvas.rotate(Math.toDegrees(pose.headTiltRad.toDouble()).toFloat())

    // 1. Sculpted Ears (far + near, responsive to ear angles)
    drawEar(canvas, -headRx * 0.56f + faceShiftX * 0.35f, -headRy * 0.72f, -0.32f + pose.leftEarAngleRad, u, fluff)
    drawEar(canvas, headRx * 0.48f + faceShiftX * 0.35f, -headRy * 0.72f, 0.30f + pose.rightEarAngleRad, u, fluff)

    // 2. Rounded Sculpted Cheek Head Contour
    headPath.reset()
    headPath.moveTo(0f, -headRy)
    headPath.cubicTo(headRx * 0.88f, -headRy, headRx * 1.08f, -headRy * 0.1f, headRx * 0.96f, headRy * 0.52f)
    headPath.cubicTo(headRx * 0.75f, headRy * 1.02f, -headRx * 0.75f, headRy * 1.02f, -headRx * 0.96f, headRy * 0.52f)
    headPath.cubicTo(-headRx * 1.08f, -headRy * 0.1f, -headRx * 0.88f, -headRy, 0f, -headRy)
    headPath.close()

    canvas.drawPath(headPath, coatPaint)

    // Tuxedo muzzle/chin mask OR soft lighter cheek/chin highlight
    if (spec.hasTuxedoBibAndSocks) {
      workRect.set(
        faceShiftX - headRx * 0.46f,
        headRy * 0.12f,
        faceShiftX + headRx * 0.46f,
        headRy * 0.94f,
      )
      canvas.drawOval(workRect, secondaryPaint)
    } else if (spec.variant.storageValue != "white_fluffy") {
      workRect.set(
        faceShiftX - headRx * 0.40f,
        headRy * 0.22f,
        faceShiftX + headRx * 0.40f,
        headRy * 0.90f,
      )
      canvas.drawOval(workRect, secondaryPaint)
    }

    // Tabby forehead "M" + cheek whisker stripes
    if (spec.hasTabbyStripes) {
      markingPaint.strokeWidth = 0.024f * u
      val mx = faceShiftX * 0.65f
      val my = -headRy * 0.55f
      canvas.drawLine(mx - 0.045f * u, my - 0.02f * u, mx - 0.025f * u, my + 0.04f * u, markingPaint)
      canvas.drawLine(mx, my - 0.03f * u, mx, my + 0.04f * u, markingPaint)
      canvas.drawLine(mx + 0.045f * u, my - 0.02f * u, mx + 0.025f * u, my + 0.04f * u, markingPaint)
      // Cheek stripes
      canvas.drawLine(-headRx * 0.85f, headRy * 0.10f, -headRx * 0.60f, headRy * 0.15f, markingPaint)
      canvas.drawLine(headRx * 0.85f, headRy * 0.10f, headRx * 0.60f, headRy * 0.15f, markingPaint)
    }

    canvas.drawPath(headPath, outlinePaint)

    // 3. Expressive Eyes (blink curves, colored iris, dynamic pupil tracking, bright catchlight)
    val eyeY = -headRy * 0.04f
    val eyeSpan = headRx * 0.43f
    drawEye(canvas, faceShiftX - eyeSpan, eyeY, u, pose)
    drawEye(canvas, faceShiftX + eyeSpan, eyeY, u, pose)

    // 4. Nose + cute ":3" mouth + subtle whiskers
    val noseX = faceShiftX
    val noseY = headRy * 0.28f
    val nr = 0.032f * u
    workRect.set(noseX - nr, noseY - nr * 0.7f, noseX + nr, noseY + nr * 0.6f)
    canvas.drawOval(workRect, nosePaint)

    if (pose.expression == CatExpression.YAWN && pose.yawnAmount > 0.12f) {
      val yr = 0.055f * u * pose.yawnAmount
      workRect.set(noseX - yr * 0.85f, noseY + 0.02f * u, noseX + yr * 0.85f, noseY + 0.02f * u + yr * 1.4f)
      canvas.drawOval(workRect, earInnerPaint)
      canvas.drawOval(workRect, mouthPaint)
    } else {
      mouthPath.reset()
      mouthPath.moveTo(noseX, noseY + nr * 0.55f)
      mouthPath.quadTo(noseX - 0.035f * u, noseY + 0.08f * u, noseX - 0.068f * u, noseY + 0.045f * u)
      mouthPath.moveTo(noseX, noseY + nr * 0.55f)
      mouthPath.quadTo(noseX + 0.035f * u, noseY + 0.08f * u, noseX + 0.068f * u, noseY + 0.045f * u)
      canvas.drawPath(mouthPath, mouthPaint)
    }

    val sway = pose.whiskerSway * u
    for (side in -1..1 step 2) {
      val wx = faceShiftX + side * headRx * 0.50f
      val tipX = faceShiftX + side * headRx * 1.18f
      canvas.drawLine(wx, noseY - 0.01f * u, tipX, noseY - 0.045f * u + sway, whiskerPaint)
      canvas.drawLine(wx, noseY + 0.025f * u, tipX, noseY + 0.035f * u + sway, whiskerPaint)
    }

    canvas.restore()
  }

  private fun drawEar(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    tiltRad: Float,
    u: Float,
    fluff: Float,
  ) {
    val w = 0.105f * u * fluff
    val h = 0.165f * u
    canvas.save()
    canvas.translate(cx, cy)
    canvas.rotate(Math.toDegrees(tiltRad.toDouble()).toFloat())

    earPath.reset()
    earPath.moveTo(-w, 0.06f * u)
    earPath.quadTo(-w * 0.2f, -h * 0.95f, 0f, -h)
    earPath.quadTo(w * 0.2f, -h * 0.95f, w, 0.06f * u)
    earPath.close()
    canvas.drawPath(earPath, coatPaint)
    canvas.drawPath(earPath, outlinePaint)

    earInnerPath.reset()
    earInnerPath.moveTo(-w * 0.52f, 0.02f * u)
    earInnerPath.lineTo(0f, -h * 0.68f)
    earInnerPath.lineTo(w * 0.52f, 0.02f * u)
    earInnerPath.close()
    canvas.drawPath(earInnerPath, earInnerPaint)

    canvas.restore()
  }

  private fun drawEye(
    canvas: Canvas,
    cx: Float,
    cy: Float,
    u: Float,
    pose: CatPose,
  ) {
    val open = pose.blinkOpenness.coerceIn(0f, 1f)
    val rx = 0.066f * u
    val ry = 0.072f * u

    if (pose.expression == CatExpression.HAPPY && open > 0.4f) {
      // Joyful "^" eye arc
      mouthPath.reset()
      mouthPath.moveTo(cx - rx * 0.85f, cy + ry * 0.25f)
      mouthPath.quadTo(cx, cy - ry * 0.75f, cx + rx * 0.85f, cy + ry * 0.25f)
      canvas.drawPath(mouthPath, lidPaint)
      return
    }

    if (open <= 0.14f) {
      // Closed blink / sleeping curved lid
      mouthPath.reset()
      mouthPath.moveTo(cx - rx * 0.9f, cy)
      mouthPath.quadTo(cx, cy + ry * 0.45f, cx + rx * 0.9f, cy)
      canvas.drawPath(mouthPath, lidPaint)
      return
    }

    val curRy = ry * open
    workRect.set(cx - rx, cy - curRy, cx + rx, cy + curRy)
    canvas.drawOval(workRect, eyeWhitePaint)

    val irisScale = if (pose.expression == CatExpression.INNOCENT) 0.94f else 0.86f
    val px = cx + pose.pupilOffsetX * rx * 0.45f
    val py = cy + pose.pupilOffsetY * curRy * 0.42f
    workRect.set(
      px - rx * irisScale,
      py - curRy * irisScale,
      px + rx * irisScale,
      py + curRy * irisScale,
    )
    canvas.drawOval(workRect, irisPaint)

    // Wide innocent pupils vs alert feline slit
    val pupilW = if (pose.expression == CatExpression.INNOCENT) rx * 0.62f else rx * 0.42f
    val pupilH = curRy * 0.70f
    workRect.set(px - pupilW, py - pupilH, px + pupilW, py + pupilH)
    canvas.drawOval(workRect, pupilPaint)

    // Bright specular catchlight for lifelike expression
    if (open > 0.35f) {
      canvas.drawCircle(px - rx * 0.22f, py - curRy * 0.26f, rx * 0.24f, catchlightPaint)
    }

    // Subtle upper lash line
    mouthPath.reset()
    mouthPath.moveTo(cx - rx, cy - curRy * 0.15f)
    mouthPath.quadTo(cx, cy - curRy * 1.15f, cx + rx, cy - curRy * 0.15f)
    canvas.drawPath(mouthPath, lidPaint)
  }
}
