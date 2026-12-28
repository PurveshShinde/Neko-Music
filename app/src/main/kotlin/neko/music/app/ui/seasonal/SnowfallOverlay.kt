package neko.music.app.ui.seasonal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
// Cat companion deferred to a future seasonal release: import neko.music.app.ui.seasonal.companion.NekoCompanionEngine

val LocalSnowfallController = staticCompositionLocalOf<SnowfallController?> { null }

/**
 * Reports a floating pill/capsule's root coordinates to [LocalSnowfallController] so snow
 * and the companion cat operate strictly along active curved pill contours on app screens.
 */
fun Modifier.trackSnowCapsule(
  capsuleId: String,
  cornerRadiusDp: Dp = 28.dp,
  isVisible: Boolean = true,
): Modifier = composed {
  val controller = LocalSnowfallController.current ?: return@composed this
  val densityPx = with(LocalDensity.current) { cornerRadiusDp.toPx() }

  DisposableEffect(controller, capsuleId, isVisible) {
    if (!isVisible) {
      controller.unregisterCapsule(capsuleId)
    }
    onDispose {
      controller.unregisterCapsule(capsuleId)
    }
  }

  if (!isVisible) {
    this
  } else {
    onGloballyPositioned { coords ->
      if (!coords.isAttached) {
        controller.unregisterCapsule(capsuleId)
        return@onGloballyPositioned
      }
      val rect = coords.boundsInRoot()
      if (rect.width > 24f && rect.height > 12f) {
        controller.registerCapsule(
          CapsuleBounds(
            id = capsuleId,
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            cornerRadiusPx = densityPx,
          )
        )
      } else {
        controller.unregisterCapsule(capsuleId)
      }
    }
  }
}

/**
 * Passive Jetpack Compose host for [SnowfallRenderer] using pure [Canvas] (zero full-screen
 * pointer interception so all underlying app UI remains 100% clickable and scrollable), plus
 * strictly scoped capsule-top strips for rolling/carrying snowballs and petting the cat companion.
 */
@Composable
fun SnowfallOverlay(
  controller: SnowfallController,
  modifier: Modifier = Modifier,
) {
  val state by controller.state.collectAsState()
  val lifecycleOwner = LocalLifecycleOwner.current
  val density = LocalDensity.current.density

  val renderer = remember { SnowfallRenderer() }
  val frameTick = remember { mutableLongStateOf(0L) }
  val canvasSize = remember { FloatArray(2) }

  DisposableEffect(controller, lifecycleOwner) {
    renderer.attachCapsuleManager(controller.capsuleSnow)
    // Cat companion deferred to a future seasonal release: renderer.attachCatEngine(controller.nekoCompanion)
    val lifecycle = lifecycleOwner.lifecycle
    controller.setScreenActive(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))

    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> controller.setScreenActive(true)
        Lifecycle.Event.ON_STOP -> controller.setScreenActive(false)
        else -> Unit
      }
    }
    lifecycle.addObserver(observer)
    onDispose {
      lifecycle.removeObserver(observer)
      controller.setScreenActive(false)
    }
  }

  SideEffect {
    renderer.attachCapsuleManager(controller.capsuleSnow)
    // Cat companion deferred to a future seasonal release: renderer.attachCatEngine(controller.nekoCompanion)
    renderer.applyState(state, density)
  }

  LaunchedEffect(state, density) {
    frameTick.longValue++
  }

  LaunchedEffect(state.isAnimating, state.config, state.catVariant, density) {
    if (!state.isAnimating) return@LaunchedEffect
    var lastFrameTimeNanos = 0L
    while (true) {
      withFrameNanos { frameTimeNanos ->
        val dtSeconds =
          if (lastFrameTimeNanos == 0L) {
            0f
          } else {
            ((frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f)
              .coerceIn(0f, SnowfallEngine.MAX_FRAME_DELTA_SECONDS)
          }
        lastFrameTimeNanos = frameTimeNanos
        val w = canvasSize[0]
        val h = canvasSize[1]
        if (dtSeconds > 0f && w > 0f && h > 0f) {
          renderer.step(dtSeconds, w, h, density)
          frameTick.longValue++
        }
      }
    }
  }

  if (!state.config.enabled && !state.isCatEnabled) return

  val stripHeightDp = 42.dp
  val stripAbovePx = remember(density) { 24f * density }

  Box(modifier = modifier) {
    // Pure Canvas has zero PointerInputModifier nodes: all touches pass cleanly to underlying UI.
    Canvas(
      modifier =
        Modifier.fillMaxSize().onSizeChanged { size ->
          canvasSize[0] = size.width.toFloat()
          canvasSize[1] = size.height.toFloat()
          renderer.syncDimensions(canvasSize[0], canvasSize[1], density)
        }
    ) {
      @Suppress("UNUSED_VARIABLE")
      val tick = frameTick.longValue
      drawIntoCanvas { canvas ->
        renderer.draw(canvas.nativeCanvas, size.width, size.height, density)
      }
    }

    if (state.isCapsulesVisible && state.isScreenActive) {
      // Interactive capsule rim strips for rolling/carrying snowballs (strictly pass-through outside snow).
      state.capsules.values.forEach { capsule ->
        val widthDp = with(LocalDensity.current) { capsule.width.toDp() }
        val stripTopPx = (capsule.top - stripAbovePx).coerceAtLeast(0f)

        Box(
          modifier =
            Modifier.offset { IntOffset(capsule.left.roundToInt(), stripTopPx.roundToInt()) }
              .size(width = widthDp, height = stripHeightDp)
              .pointerInput(capsule.id, capsule.left, stripTopPx, density) {
                awaitEachGesture {
                  val down = awaitFirstDown(requireUnconsumed = false)
                  val rootDownX = capsule.left + down.position.x
                  val rootDownY = stripTopPx + down.position.y

                  val hitSnow =
                    state.config.enabled &&
                      controller.capsuleSnow.canInteractAt(capsule.id, rootDownX, rootDownY, density)

                  if (!hitSnow) {
                    /* Cat companion deferred to a future seasonal release.
                    // Check if tap landed directly on the cat above this capsule.
                    val anchor =
                      if (state.isCatEnabled) {
                        controller.nekoCompanion.currentAnchorPx(controller.capsuleSnow)
                      } else {
                        null
                      }
                    val catHit =
                      anchor != null &&
                        abs(rootDownX - anchor.first) <= 22f * density &&
                        rootDownY in (anchor.second - NekoCompanionEngine.CAT_BASE_HEIGHT_DP * 1.1f * density)..(anchor.second + 6f * density)
                    if (catHit) {
                      val up = waitForUpOrCancellation()
                      if (up != null && controller.nekoCompanion.onTappedByUser()) {
                        frameTick.longValue++
                      }
                    }
                    */
                    return@awaitEachGesture
                  }

                  var draggedBallId: Int? = null
                  var totalMove = 0f

                  val dragResult =
                    drag(down.id) { change ->
                      val delta = change.positionChange()
                      totalMove += hypot(delta.x, delta.y)
                      if (draggedBallId == null && (abs(delta.x) > 2.5f || abs(delta.y) > 2.5f)) {
                        draggedBallId =
                          controller.capsuleSnow.beginDrag(capsule.id, rootDownX, rootDownY, density)
                      }
                      draggedBallId?.let { ballId ->
                        controller.capsuleSnow.updateDrag(
                          capsuleId = capsule.id,
                          ballId = ballId,
                          dragDeltaXPx = delta.x,
                          dragDeltaYPx = delta.y,
                          density = density,
                        )
                        change.consume()
                        frameTick.longValue++
                      }
                    }

                  val activeBallId = draggedBallId
                  if (activeBallId != null) {
                    controller.capsuleSnow.endDrag(capsule.id, activeBallId, density)
                    frameTick.longValue++
                  } else if (!dragResult || totalMove < 12f * density) {
                    if (controller.capsuleSnow.onTap(capsule.id, rootDownX, rootDownY, density)) {
                      frameTick.longValue++
                    }
                  }
                }
              }
        )
      }
    }
  }
}
