package neko.music.app.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Pure math state helper for [NekoSquigglyProgressIndicator] enabling deterministic unit tests. */
object SquigglyProgressMath {
  fun sanitizeDeterminateProgress(progress: Float): Float =
    if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)

  /**
   * Ensures live download progress stays monotonic while keeping real download accuracy; a reset to
   * `0f` (e.g. Retry) resets tracking cleanly, while tiny HTTP chunk jitter doesn't flicker backward.
   */
  fun monotonicUpdate(previous: Float?, incoming: Float?): Float? {
    if (incoming == null || incoming < 0f || incoming.isNaN()) return null
    val clamped = incoming.coerceIn(0f, 1f)
    if (previous == null || previous < 0f) return clamped
    return max(previous, clamped)
  }

  fun indeterminateSpan(cycleFraction: Float): Pair<Float, Float> {
    val t = ((cycleFraction % 1f) + 1f) % 1f
    val head = (t * 1.45f).coerceIn(0f, 1f)
    val tail = ((t - 0.35f) * 1.45f).coerceIn(0f, 1f)
    return if (head > tail) tail to head else 0f to 0.28f
  }
}

/**
 * Play-Store-inspired animated squiggly download progress indicator rendered with native Compose
 * [Canvas].
 *
 * - Pass a non-null [progress] in `0f..1f` for determinate download filling.
 * - Pass `null` (or negative) for smooth indeterminate motion without fabricating any percentage.
 */
@Composable
fun NekoSquigglyProgressIndicator(
  progress: Float?,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.primary,
  trackColor: Color = MaterialTheme.colorScheme.surfaceVariant,
  strokeWidth: Dp = 3.5.dp,
  waveAmplitude: Dp = 2.6.dp,
  wavelength: Dp = 24.dp,
  isAnimating: Boolean = true,
) {
  val isDeterminate = progress != null && progress >= 0f
  val targetProgress = if (isDeterminate) SquigglyProgressMath.sanitizeDeterminateProgress(progress) else 0f
  val animatedProgress by
    animateFloatAsState(
      targetValue = targetProgress,
      animationSpec = tween(durationMillis = 220),
      label = "squigglyDownloadProgress",
    )

  val infiniteTransition = rememberInfiniteTransition(label = "squigglyWavePhase")
  val phaseShift by
    if (isAnimating) {
      infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
          ),
        label = "wavePhase",
      )
    } else {
      remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }

  val indeterminateCycle by
    if (isAnimating && !isDeterminate) {
      infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
          ),
        label = "indeterminateCycle",
      )
    } else {
      remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    }

  val wavePath = remember { Path() }

  val semanticsModifier =
    if (isDeterminate) {
      Modifier.semantics {
        progressBarRangeInfo = ProgressBarRangeInfo(targetProgress, 0f..1f)
      }
    } else {
      Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }
    }

  Canvas(
    modifier =
      modifier
        .fillMaxWidth()
        .height(14.dp)
        .then(semanticsModifier)
  ) {
    val strokePx = strokeWidth.toPx().coerceAtLeast(2f)
    val ampPx = waveAmplitude.toPx().coerceAtMost((size.height - strokePx) * 0.48f)
    val wavelengthPx = wavelength.toPx().coerceAtLeast(12f)
    val centerY = size.height * 0.5f
    val padX = strokePx * 0.5f
    val usableWidth = (size.width - padX * 2f).coerceAtLeast(1f)

    // Inactive background track across full span.
    drawLine(
      color = trackColor,
      start = Offset(padX, centerY),
      end = Offset(padX + usableWidth, centerY),
      strokeWidth = strokePx * 0.88f,
      cap = StrokeCap.Round,
    )

    val (startNorm, endNorm) =
      if (isDeterminate) {
        0f to animatedProgress
      } else {
        SquigglyProgressMath.indeterminateSpan(indeterminateCycle)
      }

    val startX = padX + usableWidth * startNorm
    val endX = padX + usableWidth * endNorm
    val activeSpan = endX - startX
    if (activeSpan <= 1.5f) return@Canvas

    val stepPx = 3f
    val twoPiOverLambda = (2.0 * PI / wavelengthPx).toFloat()
    val fadeLength = min(activeSpan * 0.25f, wavelengthPx * 0.45f).coerceAtLeast(1f)

    wavePath.reset()
    var x = startX
    var first = true
    while (x <= endX) {
      val edgeDist = min(x - startX, endX - x)
      val edgeEnvelope = (edgeDist / fadeLength).coerceIn(0f, 1f)
      val y = centerY + sin(x * twoPiOverLambda - phaseShift) * ampPx * edgeEnvelope
      if (first) {
        wavePath.moveTo(x, y)
        first = false
      } else {
        wavePath.lineTo(x, y)
      }
      if (x == endX) break
      x = min(x + stepPx, endX)
    }

    drawPath(
      path = wavePath,
      color = color,
      style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}
