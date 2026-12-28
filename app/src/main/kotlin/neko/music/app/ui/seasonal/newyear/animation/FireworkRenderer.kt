package neko.music.app.ui.seasonal.newyear.animation

import android.graphics.Canvas
import android.graphics.Paint

/**
 * Allocation-free Android Canvas renderer for procedural New Year fireworks: draws ascending mortar
 * rocket trails, soft ignition blooms, continuous tapered streak trails, and vibrant ember cores.
 */
class FireworkRenderer {

  private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private val rocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }

  fun draw(canvas: Canvas, engine: NewYearFireworksEngine, density: Float) {
    // 0. Draw ascending mortar rockets before detonation.
    val rockets = engine.rockets
    for (i in rockets.indices) {
      val r = rockets[i]
      if (!r.active) continue
      val rgb = r.colorArgb and 0x00FFFFFF
      rocketPaint.color = (190 shl 24) or rgb
      rocketPaint.strokeWidth = (2.4f * density).coerceAtLeast(2f)
      canvas.drawLine(r.prevX, r.prevY, r.currentX, r.currentY, rocketPaint)

      haloPaint.color = (110 shl 24) or rgb
      canvas.drawCircle(r.currentX, r.currentY, 5.2f * density, haloPaint)

      corePaint.color = 0xFFFDF8EE.toInt()
      canvas.drawCircle(r.currentX, r.currentY, 2.2f * density, corePaint)
    }

    // 1. Expanding warm ignition bloom flash around newly detonated bursts.
    val bursts = engine.bursts
    for (i in bursts.indices) {
      val b = bursts[i]
      if (!b.active || b.ageSec > 0.30f) continue
      val t = (b.ageSec / 0.30f).coerceIn(0f, 1f)
      val alpha = ((1f - t) * (1f - t) * 125f).toInt().coerceIn(0, 125)
      if (alpha > 2) {
        val rgb = b.primaryColorArgb and 0x00FFFFFF
        bloomPaint.color = (alpha shl 24) or rgb
        canvas.drawCircle(b.originX, b.originY, (20f + t * 68f) * density, bloomPaint)
      }
    }

    // 2. Smooth tapered trails connected continuously to current particle head + saturated glow.
    val particles = engine.particles
    for (i in particles.indices) {
      val p = particles[i]
      if (!p.active || p.opacity <= 0.02f) continue
      val rgb = p.colorArgb and 0x00FFFFFF

      val count = p.trailCount
      val limit = p.trailLimit
      if (count >= 2) {
        val startIdx = (p.trailHead - count + 1 + limit * 2) % limit
        var prevX = p.trailX[startIdx]
        var prevY = p.trailY[startIdx]
        for (step in 1 until count) {
          val idx = (startIdx + step) % limit
          val curX = p.trailX[idx]
          val curY = p.trailY[idx]
          val segFrac = step.toFloat() / count.toFloat()
          val segAlpha = (p.opacity * segFrac * segFrac * 215f).toInt().coerceIn(0, 230)
          if (segAlpha > 2) {
            trailPaint.color = (segAlpha shl 24) or rgb
            trailPaint.strokeWidth = (p.baseRadiusPx * (0.35f + segFrac * 0.85f)).coerceAtLeast(1.2f)
            canvas.drawLine(prevX, prevY, curX, curY, trailPaint)
          }
          prevX = curX
          prevY = curY
        }
        // Bridge cleanly from last sampled trail point right to the live particle head.
        val tipAlpha = (p.opacity * 225f).toInt().coerceIn(0, 235)
        if (tipAlpha > 2) {
          trailPaint.color = (tipAlpha shl 24) or rgb
          trailPaint.strokeWidth = (p.baseRadiusPx * 1.15f).coerceAtLeast(1.4f)
          canvas.drawLine(prevX, prevY, p.x, p.y, trailPaint)
        }
      }

      // Outer colored glow halo
      val haloAlpha = (p.opacity * 92f).toInt().coerceIn(0, 120)
      if (haloAlpha > 2) {
        haloPaint.color = (haloAlpha shl 24) or rgb
        canvas.drawCircle(p.x, p.y, p.baseRadiusPx * 2.55f, haloPaint)
      }

      // Saturated primary particle body so colors stay rich
      val bodyAlpha = (p.opacity * 240f).toInt().coerceIn(0, 245)
      corePaint.color = (bodyAlpha shl 24) or rgb
      canvas.drawCircle(p.x, p.y, p.baseRadiusPx * 1.05f, corePaint)

      // Small hot incandescent center highlight
      val hotAlpha = (p.opacity * 210f).toInt().coerceIn(0, 220)
      corePaint.color = (hotAlpha shl 24) or 0x00FFFBF2
      canvas.drawCircle(p.x, p.y, p.baseRadiusPx * 0.50f, corePaint)
    }
  }
}
