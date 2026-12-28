package neko.music.app.ui.seasonal.newyear.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import neko.music.app.R
import neko.music.app.ui.seasonal.newyear.NewYearCelebrationController
import neko.music.app.ui.seasonal.newyear.NewYearPreviewMode
import neko.music.app.ui.seasonal.newyear.animation.FireworkRenderer
import neko.music.app.ui.seasonal.newyear.animation.NewYearFireworksEngine
import neko.music.app.ui.seasonal.newyear.animation.NewYearSnowfallEngine

private val BackdropTop = Color(0xFF04060C)
private val BackdropMid = Color(0xFF0B1120)
private val BackdropBottom = Color(0xFF060911)
private val GoldGlow = Color(0xFFF3D58D)
private val GoldAccent = Color(0xFFE8C872)
private val CreamWhite = Color(0xFFFDF8EE)
private val SubtleBlue = Color(0xFF9CD8FF)

/**
 * Full-screen cinematic Midnight Luxury New Year 2027 celebration overlay featuring:
 * - Stage 1: Backdrop darkening & soft light flash
 * - Stage 2: Random procedural weighted fireworks salvo + snowfall
 * - Stage 3: Animated HAPPY NEW YEAR! + glowing 2027 typography
 * - Stage 4: Continuous random fireworks + gentle snow + "Continue to Neko Music" dismissal
 *
 * Intentionally excludes cat companions and snowmen from the celebration view.
 */
@Composable
fun NewYearCelebrationOverlay(
  controller: NewYearCelebrationController,
  modifier: Modifier = Modifier,
) {
  val uiState by controller.state.collectAsState()
  if (!uiState.showCelebrationOverlay) return

  val context = LocalContext.current
  val density = LocalDensity.current.density
  val reducedMotion = remember(context) {
    runCatching {
      Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
  }

  val fireworksEngine = remember { NewYearFireworksEngine(controller.config) }
  val fireworkRenderer = remember { FireworkRenderer() }
  val snowEngine = remember { NewYearSnowfallEngine(controller.config.snowfallMaxParticles) }

  var frameTick by remember { mutableLongStateOf(0L) }
  var elapsedSec by remember { mutableFloatStateOf(0f) }
  var salvoFired by remember { mutableStateOf(false) }
  val canvasSize = remember { FloatArray(2) }

  LaunchedEffect(uiState.seededRandomSeed) {
    fireworksEngine.reseed(uiState.seededRandomSeed)
  }

  LaunchedEffect(uiState.showCelebrationOverlay, uiState.isScreenActive, uiState.previewMode, reducedMotion) {
    if (!uiState.showCelebrationOverlay || !uiState.isScreenActive) return@LaunchedEffect
    fireworksEngine.reset()
    elapsedSec = 0f
    salvoFired = false

    if (reducedMotion) {
      elapsedSec = 3.5f
      return@LaunchedEffect
    }

    var lastNanos = 0L
    while (true) {
      withFrameNanos { nanos ->
        val dt =
          if (lastNanos == 0L) 0.016f
          else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastNanos = nanos
        elapsedSec += dt

        val w = canvasSize[0]
        val h = canvasSize[1]
        if (w > 0f && h > 0f) {
          val mode = uiState.previewMode
          if (mode != NewYearPreviewMode.FIREWORKS_ONLY) {
            snowEngine.step(
              dtSeconds = dt,
              widthPx = w,
              heightPx = h,
              density = density,
              countOverride = (controller.config.snowfallMaxParticles * uiState.particleDensityMultiplier).toInt(),
            )
          }
          if (mode != NewYearPreviewMode.SNOWFALL_ONLY) {
            if (!salvoFired && elapsedSec >= 0.45f) {
              salvoFired = true
              fireworksEngine.triggerOpeningSalvo(w, h, density)
            }
            if (elapsedSec >= 0.45f) {
              fireworksEngine.step(
                dtSeconds = dt,
                widthPx = w,
                heightPx = h,
                density = density,
                densityMultiplier = uiState.particleDensityMultiplier,
                avoidCenterText = mode == NewYearPreviewMode.FULL,
              )
            }
          }
          frameTick++
        }
      }
    }
  }

  val stageDarknessAlpha by
    animateFloatAsState(
      targetValue = if (elapsedSec >= 0.05f) 0.94f else 0.35f,
      animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
      label = "celebrationDarken",
    )

  val flashAlpha =
    if (elapsedSec in 0.1f..1.2f) {
      (exp(-((elapsedSec - 0.35f) * (elapsedSec - 0.35f)) / 0.09f) * 0.28f).coerceIn(0f, 0.30f)
    } else {
      0f
    }

  val showTypography = uiState.previewMode == NewYearPreviewMode.FULL
  val headlineVisible = showTypography && elapsedSec >= 1.15f
  val yearVisible = showTypography && elapsedSec >= 1.50f
  val dismissVisible = elapsedSec >= 2.80f || uiState.previewMode != NewYearPreviewMode.FULL

  val headlineScale by
    animateFloatAsState(
      targetValue = if (headlineVisible) 1f else 0.92f,
      animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
      label = "headlineScale",
    )
  val headlineAlpha by
    animateFloatAsState(
      targetValue = if (headlineVisible) 1f else 0f,
      animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
      label = "headlineAlpha",
    )
  val yearScale by
    animateFloatAsState(
      targetValue = if (yearVisible) 1f else 0.88f,
      animationSpec = tween(durationMillis = 750, easing = FastOutSlowInEasing),
      label = "yearScale",
    )
  val yearAlpha by
    animateFloatAsState(
      targetValue = if (yearVisible) 1f else 0f,
      animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
      label = "yearAlpha",
    )

  val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors =
              listOf(
                BackdropTop.copy(alpha = stageDarknessAlpha),
                BackdropMid.copy(alpha = stageDarknessAlpha),
                BackdropBottom.copy(alpha = stageDarknessAlpha),
              )
          )
        )
  ) {
    // Shared Canvas rendering both New Year snowfall and random weighted fireworks.
    Canvas(
      modifier =
        Modifier.fillMaxSize().onSizeChanged { size ->
          canvasSize[0] = size.width.toFloat()
          canvasSize[1] = size.height.toFloat()
          snowEngine.syncDimensions(canvasSize[0], canvasSize[1], density)
        }
    ) {
      @Suppress("UNUSED_VARIABLE")
      val tick = frameTick

      if (flashAlpha > 0.01f) {
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(GoldGlow.copy(alpha = flashAlpha), Color.Transparent),
              center = Offset(size.width * 0.5f, size.height * 0.42f),
              radius = size.maxDimension * 0.55f,
            ),
          radius = size.maxDimension * 0.55f,
          center = Offset(size.width * 0.5f, size.height * 0.42f),
        )
      }

      if (uiState.previewMode != NewYearPreviewMode.FIREWORKS_ONLY) {
        val flakes = snowEngine.particles
        for (i in 0 until flakes.size) {
          val f = flakes[i]
          val a = (f.opacity * 255f).toInt().coerceIn(8, 255)
          val rgb = f.colorRgb and 0x00FFFFFF
          drawCircle(
            color = Color((a shl 24) or rgb),
            radius = f.radiusPx,
            center = Offset(f.x, f.y),
          )
        }
      }

      if (uiState.previewMode != NewYearPreviewMode.SNOWFALL_ONLY) {
        drawIntoCanvas { canvas ->
          fireworkRenderer.draw(canvas.nativeCanvas, fireworksEngine, density)
        }
      }
    }

    // Center Stage 3 Midnight Luxury Celebration Typography
    if (showTypography) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
          Modifier.align(Alignment.Center)
            .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 28.dp),
      ) {
        Text(
          text = "HAPPY NEW YEAR!",
          textAlign = TextAlign.Center,
          style =
            TextStyle(
              fontSize = 21.sp,
              fontWeight = FontWeight.SemiBold,
              letterSpacing = 4.2.sp,
              shadow = Shadow(color = GoldGlow.copy(alpha = 0.42f), blurRadius = 18f),
            ),
          color = CreamWhite,
          modifier =
            Modifier.graphicsLayer {
              scaleX = headlineScale
              scaleY = headlineScale
              alpha = headlineAlpha
            },
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
          text = controller.config.targetYear.toString(),
          textAlign = TextAlign.Center,
          style =
            TextStyle(
              fontSize = 64.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 4.sp,
              fontFeatureSettings = "tnum",
              shadow = Shadow(color = GoldGlow.copy(alpha = 0.55f), blurRadius = 28f),
            ),
          color = GoldGlow,
          modifier =
            Modifier.graphicsLayer {
              scaleX = yearScale
              scaleY = yearScale
              alpha = yearAlpha
            },
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text = "A new year. A new soundtrack.",
          textAlign = TextAlign.Center,
          style =
            MaterialTheme.typography.bodyMedium.copy(
              letterSpacing = 0.8.sp,
              fontWeight = FontWeight.Medium,
            ),
          color = SubtleBlue.copy(alpha = 0.88f),
          modifier = Modifier.graphicsLayer { alpha = yearAlpha },
        )
      }
    }

    // Top-right close icon + bottom Continue pill (fade in gently after Stage 3 intro)
    Box(
      modifier =
        Modifier.fillMaxSize().windowInsetsPadding(safeInsets).padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
      AnimatedVisibility(
        visible = dismissVisible,
        enter = fadeIn(tween(500)),
        exit = fadeOut(tween(250)),
        modifier = Modifier.align(Alignment.TopEnd),
      ) {
        IconButton(onClick = { controller.dismissCelebration() }) {
          Icon(
            painter = painterResource(R.drawable.close),
            contentDescription = "Close celebration",
            tint = CreamWhite.copy(alpha = 0.78f),
            modifier = Modifier.size(22.dp),
          )
        }
      }

      AnimatedVisibility(
        visible = dismissVisible,
        enter = fadeIn(tween(650)),
        exit = fadeOut(tween(250)),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp),
      ) {
        Button(
          onClick = { controller.dismissCelebration() },
          shape = CircleShape,
          border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.55f)),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = Color(0xCC11192B),
              contentColor = CreamWhite,
            ),
        ) {
          Text(
            text = "Continue to Neko Music",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }
    }
  }
}
