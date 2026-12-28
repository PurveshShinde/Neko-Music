package neko.music.app.ui.seasonal.newyear.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import neko.music.app.ui.seasonal.newyear.NewYearCelebrationController
import neko.music.app.ui.seasonal.newyear.animation.NewYearSnowfallEngine

val LocalNewYearController = staticCompositionLocalOf<NewYearCelebrationController?> { null }
val LocalNewYearDebugPersist = staticCompositionLocalOf<((Long?) -> Unit)?> { null }

private val ChampagneGold = Color(0xFFE8C872)

/**
 * Material You / Pixel UI Home screen countdown banner styled after [WrappedBannerCard],
 * featuring a mechanical 3D split-flap countdown clock, theme-adaptive colors, subtle snow, and
 * automatic removal once the countdown completes.
 */
@Composable
fun NewYearCountdownCard(
  controller: NewYearCelebrationController,
  @Suppress("UNUSED_PARAMETER") onPersistDebugTarget: ((Long?) -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  val uiState by controller.state.collectAsState()
  val countdown = uiState.countdown
  if (!uiState.showCountdownCard || countdown.isZero) return

  val context = LocalContext.current
  val density = LocalDensity.current.density
  val reducedMotion = remember(context) {
    runCatching {
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
  }

  val snowEngine = remember { NewYearSnowfallEngine(maxParticles = 16) }
  var frameTick by remember { mutableLongStateOf(0L) }
  val boxSize = remember { FloatArray(2) }

  LaunchedEffect(uiState.isScreenActive, uiState.phase, reducedMotion) {
    if (!uiState.isScreenActive || !uiState.isNewYearSnowActive || reducedMotion) return@LaunchedEffect
    var lastNanos = 0L
    while (true) {
      withFrameNanos { nanos ->
        val dt =
          if (lastNanos == 0L) 0f
          else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastNanos = nanos
        val w = boxSize[0]
        val h = boxSize[1]
        if (dt > 0f && w > 0f && h > 0f) {
          snowEngine.step(dt, w, h, density, countOverride = 14)
          frameTick++
        }
      }
    }
  }

  val cardShape = RoundedCornerShape(24.dp)
  val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
  val tileColor = MaterialTheme.colorScheme.surfaceContainerHighest
  val primaryColor = MaterialTheme.colorScheme.primary
  val isLightSurface = containerColor.luminance() > 0.5f

  Surface(
    shape = cardShape,
    color = containerColor,
    tonalElevation = 2.dp,
    border =
      BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
      ),
    modifier = modifier.fillMaxWidth().clip(cardShape),
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .onSizeChanged { size ->
            boxSize[0] = size.width.toFloat()
            boxSize[1] = size.height.toFloat()
            snowEngine.syncDimensions(boxSize[0], boxSize[1], density, countOverride = 14)
          }
    ) {
      Canvas(modifier = Modifier.matchParentSize()) {
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(primaryColor.copy(alpha = 0.12f), Color.Transparent),
              center = Offset(size.width * 0.85f, size.height * 0.25f),
              radius = size.width * 0.55f,
            ),
          radius = size.width * 0.55f,
          center = Offset(size.width * 0.85f, size.height * 0.25f),
        )

        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        val particles = snowEngine.particles
        val primaryRgb =
          ((primaryColor.red * 255f).toInt() and 0xFF shl 16) or
            ((primaryColor.green * 255f).toInt() and 0xFF shl 8) or
            ((primaryColor.blue * 255f).toInt() and 0xFF)
        for (i in 0 until particles.size) {
          val p = particles[i]
          val a = (p.opacity * if (isLightSurface) 0.42f else 0.50f).coerceIn(0.08f, 0.65f)
          val rgb = if (isLightSurface) primaryRgb else (p.colorRgb and 0x00FFFFFF)
          drawCircle(
            color = Color((a * 255).toInt() shl 24 or rgb),
            radius = p.radiusPx * 0.85f,
            center = Offset(p.x, p.y),
          )
        }
      }

      Row(
        modifier =
          Modifier.fillMaxWidth()
            .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Pixel-style Tonal Squircle Leading Year Badge matching WrappedBannerCard
        Box(
          modifier =
            Modifier.width(46.dp)
              .height(46.dp)
              .clip(RoundedCornerShape(14.dp))
              .background(MaterialTheme.colorScheme.primaryContainer),
          contentAlignment = Alignment.Center,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
              text = "20",
              style =
                MaterialTheme.typography.labelSmall.copy(
                  fontSize = 9.sp,
                  fontWeight = FontWeight.Bold,
                  lineHeight = 9.sp,
                ),
              color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
            )
            Text(
              text = (controller.config.targetYear % 100).toString().padStart(2, '0'),
              style =
                MaterialTheme.typography.titleMedium.copy(
                  fontSize = 15.sp,
                  fontWeight = FontWeight.ExtraBold,
                  lineHeight = 16.sp,
                ),
              color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.Center,
        ) {
          Text(
            text = "COUNTING DOWN TO ${controller.config.targetYear}",
            style =
              MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                fontSize = 10.sp,
              ),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          Spacer(modifier = Modifier.height(5.dp))

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CountdownUnit(
              value = countdown.days,
              label = "DAYS",
              tileColor = tileColor,
              reducedMotion = reducedMotion,
              modifier = Modifier.weight(1f),
            )
            CountdownSeparator()
            CountdownUnit(
              value = countdown.hours,
              label = "HOURS",
              tileColor = tileColor,
              reducedMotion = reducedMotion,
              modifier = Modifier.weight(1f),
            )
            CountdownSeparator()
            CountdownUnit(
              value = countdown.minutes,
              label = "MINUTES",
              tileColor = tileColor,
              reducedMotion = reducedMotion,
              modifier = Modifier.weight(1f),
            )
            CountdownSeparator()
            CountdownUnit(
              value = countdown.seconds,
              label = "SECONDS",
              tileColor = tileColor,
              reducedMotion = reducedMotion,
              modifier = Modifier.weight(1f),
            )
          }

          Spacer(modifier = Modifier.height(5.dp))

          Text(
            text = "A new year. A new soundtrack.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}

@Composable
private fun CountdownUnit(
  value: Int,
  label: String,
  tileColor: Color,
  reducedMotion: Boolean,
  modifier: Modifier = Modifier,
) {
  val formatted = String.format(Locale.US, "%02d", value)
  Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
      for (index in formatted.indices) {
        FlipDigit(
          digit = formatted[index],
          tileColor = tileColor,
          textColor = MaterialTheme.colorScheme.onSurface,
          dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
          reducedMotion = reducedMotion,
        )
      }
    }
    Spacer(modifier = Modifier.height(3.dp))
    Text(
      text = label,
      style =
        TextStyle(
          fontSize = 7.5.sp,
          fontWeight = FontWeight.SemiBold,
          letterSpacing = 0.7.sp,
        ),
      color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
      maxLines = 1,
    )
  }
}

/**
 * Mechanical 3D split-flap single digit tile: top flap folds down 0°..-90° over the first half of
 * the flip, then the bottom flap unfolds +90°..0° down into place with camera perspective.
 */
@Composable
private fun FlipDigit(
  digit: Char,
  tileColor: Color,
  textColor: Color,
  dividerColor: Color,
  reducedMotion: Boolean,
  digitWidth: Dp = 20.dp,
  digitHeight: Dp = 30.dp,
) {
  var previousDigit by remember { mutableStateOf(digit) }
  var displayDigit by remember { mutableStateOf(digit) }
  val flipProgress = remember { Animatable(1f) }

  LaunchedEffect(digit, reducedMotion) {
    if (digit == displayDigit) return@LaunchedEffect
    if (reducedMotion) {
      previousDigit = digit
      displayDigit = digit
      flipProgress.snapTo(1f)
    } else {
      previousDigit = displayDigit
      displayDigit = digit
      flipProgress.snapTo(0f)
      flipProgress.animateTo(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
      )
      previousDigit = digit
    }
  }

  val p = flipProgress.value
  val halfHeight = digitHeight / 2f
  val tileShape = RoundedCornerShape(6.dp)

  Box(
    modifier =
      Modifier.width(digitWidth)
        .height(digitHeight)
        .clip(tileShape)
        .background(tileColor)
  ) {
    // Static upper half reveals the incoming digit behind the falling top flap.
    DigitHalfCard(
      digit = displayDigit,
      isTop = true,
      fullHeight = digitHeight,
      halfHeight = halfHeight,
      tileColor = tileColor,
      textColor = textColor,
      modifier = Modifier.align(Alignment.TopCenter),
    )

    // Static lower half keeps the outgoing digit until covered by the unfolding bottom flap.
    DigitHalfCard(
      digit = if (p < 1f) previousDigit else displayDigit,
      isTop = false,
      fullHeight = digitHeight,
      halfHeight = halfHeight,
      tileColor = tileColor,
      textColor = textColor,
      modifier = Modifier.align(Alignment.BottomCenter),
    )

    // First half of flip: outgoing top half folds forward/down to -90 degrees.
    if (p < 0.5f) {
      val local = (p * 2f).coerceIn(0f, 1f)
      DigitHalfCard(
        digit = previousDigit,
        isTop = true,
        fullHeight = digitHeight,
        halfHeight = halfHeight,
        tileColor = tileColor,
        textColor = textColor.copy(alpha = 1f - local * 0.25f),
        modifier =
          Modifier.align(Alignment.TopCenter).graphicsLayer {
            cameraDistance = 12f * density
            transformOrigin = TransformOrigin(0.5f, 1f)
            rotationX = -90f * local
          },
      )
    }

    // Second half of flip: incoming bottom half swings from +90 degrees flat down into 0 degrees.
    if (p in 0.5f..0.999f) {
      val local = ((p - 0.5f) * 2f).coerceIn(0f, 1f)
      DigitHalfCard(
        digit = displayDigit,
        isTop = false,
        fullHeight = digitHeight,
        halfHeight = halfHeight,
        tileColor = tileColor,
        textColor = textColor.copy(alpha = 0.78f + local * 0.22f),
        modifier =
          Modifier.align(Alignment.BottomCenter).graphicsLayer {
            cameraDistance = 12f * density
            transformOrigin = TransformOrigin(0.5f, 0f)
            rotationX = 90f * (1f - local)
          },
      )
    }

    // Subtle mechanical split-flap hinge line across the middle
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(0.6.dp)
          .align(Alignment.Center)
          .background(dividerColor)
    )
  }
}

@Composable
private fun DigitHalfCard(
  digit: Char,
  isTop: Boolean,
  fullHeight: Dp,
  halfHeight: Dp,
  tileColor: Color,
  textColor: Color,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .height(halfHeight)
        .clipToBounds()
        .background(tileColor)
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth().layout { measurable, constraints ->
          val fullH = fullHeight.roundToPx()
          val halfH = halfHeight.roundToPx()
          val placeable =
            measurable.measure(constraints.copy(minHeight = fullH, maxHeight = fullH))
          layout(placeable.width, halfH) {
            placeable.placeRelative(0, if (isTop) 0 else -halfH)
          }
        },
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = digit.toString(),
        style =
          TextStyle(
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFeatureSettings = "tnum",
          ),
        color = textColor,
      )
    }
  }
}

@Composable
private fun CountdownSeparator() {
  Text(
    text = ":",
    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
    color = ChampagneGold.copy(alpha = 0.90f),
    modifier = Modifier.padding(bottom = 12.dp, start = 1.dp, end = 1.dp),
  )
}
