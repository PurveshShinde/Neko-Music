package neko.music.app.ui.seasonal

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View

/**
 * Lightweight, non-touch-intercepting custom View rendering natural seasonal snowfall and
 * capsule-top snow elements via [SnowfallRenderer].
 */
class SnowfallView @JvmOverloads constructor(
  context: Context,
  attrs: AttributeSet? = null,
  defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

  private val renderer = SnowfallRenderer()
  private val density = resources.displayMetrics.density

  private var config: SnowfallConfig = SnowfallConfig()
  private var screenActive: Boolean = true

  private var lastFrameTimeNanos: Long = 0L
  private var isLoopScheduled: Boolean = false

  private val frameCallback = object : Choreographer.FrameCallback {
    override fun doFrame(frameTimeNanos: Long) {
      isLoopScheduled = false
      if (!shouldAnimate()) return

      val dtSeconds =
        if (lastFrameTimeNanos == 0L) {
          0f
        } else {
          ((frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f)
            .coerceIn(0f, SnowfallEngine.MAX_FRAME_DELTA_SECONDS)
        }
      lastFrameTimeNanos = frameTimeNanos

      if (dtSeconds > 0f) {
        renderer.step(
          dtSeconds = dtSeconds,
          widthPx = width.toFloat(),
          heightPx = height.toFloat(),
          density = density,
        )
        invalidate()
      }
      scheduleNextFrame()
    }
  }

  init {
    isClickable = false
    isFocusable = false
    importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
  }

  fun attachCapsuleManager(manager: CapsuleSnowManager?) {
    renderer.attachCapsuleManager(manager)
  }

  fun applyState(state: SnowfallState) {
    val configChanged = config != state.config
    val activeChanged = screenActive != state.isScreenActive
    config = state.config
    screenActive = state.isScreenActive
    renderer.applyState(state, density)

    if (!config.enabled) {
      stopAnimationLoop()
      if (configChanged) invalidate()
      return
    }

    if (width > 0 && height > 0) {
      renderer.syncDimensions(width.toFloat(), height.toFloat(), density)
    }

    if (shouldAnimate()) {
      startAnimationLoop()
    } else if (activeChanged || configChanged) {
      stopAnimationLoop()
    }
  }

  override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false

  override fun onTouchEvent(event: MotionEvent?): Boolean = false

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    if (w > 0 && h > 0 && config.enabled) {
      renderer.syncDimensions(w.toFloat(), h.toFloat(), density)
    }
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    if (width > 0 && height > 0 && config.enabled) {
      renderer.syncDimensions(width.toFloat(), height.toFloat(), density)
    }
    updateLoopForLifecycle()
  }

  override fun onDetachedFromWindow() {
    stopAnimationLoop()
    super.onDetachedFromWindow()
  }

  override fun onWindowVisibilityChanged(visibility: Int) {
    super.onWindowVisibilityChanged(visibility)
    updateLoopForLifecycle()
  }

  override fun onVisibilityChanged(changedView: View, visibility: Int) {
    super.onVisibilityChanged(changedView, visibility)
    updateLoopForLifecycle()
  }

  override fun onDraw(canvas: Canvas) {
    renderer.draw(canvas, width.toFloat(), height.toFloat(), density)
  }

  private fun shouldAnimate(): Boolean =
    config.enabled &&
      screenActive &&
      isAttachedToWindow &&
      visibility == VISIBLE &&
      windowVisibility == VISIBLE

  private fun updateLoopForLifecycle() {
    if (shouldAnimate()) {
      startAnimationLoop()
    } else {
      stopAnimationLoop()
    }
  }

  private fun startAnimationLoop() {
    if (isLoopScheduled) return
    lastFrameTimeNanos = 0L
    scheduleNextFrame()
  }

  private fun scheduleNextFrame() {
    if (isLoopScheduled || !shouldAnimate()) return
    isLoopScheduled = true
    Choreographer.getInstance().postFrameCallback(frameCallback)
  }

  private fun stopAnimationLoop() {
    if (isLoopScheduled) {
      Choreographer.getInstance().removeFrameCallback(frameCallback)
      isLoopScheduled = false
    }
    lastFrameTimeNanos = 0L
  }
}
