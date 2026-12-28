package neko.music.app.ui.seasonal

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SnowfallSystemTest {

  @Test
  fun particleDistributionMatchesDepthRatiosAndLayerCharacteristics() {
    val engine = SnowfallEngine(Random(42))
    val config = SnowfallConfig(enabled = true, particleCount = 100)
    engine.syncDimensionsAndConfig(widthPx = 1170f, heightPx = 2532f, density = 3f, rawConfig = config)

    val particles = engine.particles
    assertTrue(particles.isNotEmpty())

    val small = particles.filter { it.layer == SnowflakeLayer.SMALL }
    val medium = particles.filter { it.layer == SnowflakeLayer.MEDIUM }
    val large = particles.filter { it.layer == SnowflakeLayer.LARGE }

    val total = particles.size.toFloat()
    assertEquals(0.55f, small.size / total, 0.03f)
    assertEquals(0.30f, medium.size / total, 0.03f)
    assertEquals(0.15f, large.size / total, 0.03f)

    assertTrue(small.map { it.radiusPx }.average() < medium.map { it.radiusPx }.average())
    assertTrue(medium.map { it.radiusPx }.average() < large.map { it.radiusPx }.average())
    assertTrue(small.map { it.baseSpeedPxPerSec }.average() < large.map { it.baseSpeedPxPerSec }.average())
    assertTrue(small.map { it.opacity }.average() < large.map { it.opacity }.average())
  }

  @Test
  fun particlesFallDriftAndWrapAcrossScreenBounds() {
    val engine = SnowfallEngine(Random(7))
    val config =
      SnowfallConfig(
        enabled = true,
        particleCount = 40,
        fallingSpeedMultiplier = 1.5f,
        horizontalDriftIntensity = 1.2f,
      )
    engine.syncDimensionsAndConfig(widthPx = 1000f, heightPx = 2000f, density = 2f, rawConfig = config)

    val initialY = engine.particles.first().y
    engine.step(dtSeconds = 0.016f, widthPx = 1000f, heightPx = 2000f, rawConfig = config)
    val movedY = engine.particles.first().y
    assertTrue(movedY > initialY || movedY < 0f)

    val testFlake = engine.particles.first()
    testFlake.y = 2000f + testFlake.radiusPx + 1f
    engine.step(dtSeconds = 0.016f, widthPx = 1000f, heightPx = 2000f, rawConfig = config)
    assertTrue("Snowflake should wrap back above y=0", testFlake.y <= 0f)
  }

  @Test
  fun resizeScalesExistingParticlesProportionally() {
    val engine = SnowfallEngine(Random(11))
    val config = SnowfallConfig(enabled = true, particleCount = 60)
    engine.syncDimensionsAndConfig(widthPx = 1000f, heightPx = 2000f, density = 2f, rawConfig = config)

    val flake = engine.particles.first()
    flake.x = 500f
    flake.y = 1000f

    engine.syncDimensionsAndConfig(widthPx = 2000f, heightPx = 1000f, density = 2f, rawConfig = config)
    assertEquals(1000f, flake.x, 1f)
    assertEquals(500f, flake.y, 1f)
  }

  @Test
  fun controllerTracksLifecycleAndClampsConfig() {
    val controller = SnowfallController()
    assertFalse(controller.state.value.isAnimating)

    controller.enable()
    assertFalse("Should not animate while screen is inactive", controller.state.value.isAnimating)

    controller.setScreenActive(true)
    assertTrue(controller.state.value.isAnimating)

    controller.setScreenActive(false)
    assertFalse(controller.state.value.isAnimating)

    controller.updateConfig {
      it.copy(
        particleCount = 999,
        fallingSpeedMultiplier = 99f,
        particleOpacity = 2.0f,
      )
    }
    assertEquals(SnowfallConfig.MAX_PARTICLE_COUNT, controller.state.value.config.particleCount)
    assertEquals(4.0f, controller.state.value.config.fallingSpeedMultiplier, 0.001f)
    assertEquals(1.0f, controller.state.value.config.particleOpacity, 0.001f)
  }

  @Test
  fun snowfallViewNeverInterceptsTouchesAndRendersOntoCanvas() {
    val context = RuntimeEnvironment.getApplication()
    val view = SnowfallView(context)
    assertFalse(view.isClickable)
    assertFalse(view.isFocusable)
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, view.importantForAccessibility)

    val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
    assertFalse(view.dispatchTouchEvent(downEvent))
    assertFalse(view.onTouchEvent(downEvent))
    downEvent.recycle()

    view.measure(
      View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
      View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
    )
    view.layout(0, 0, 1080, 1920)
    view.applyState(
      SnowfallState(
        config = SnowfallConfig(enabled = true, particleCount = 78),
        isScreenActive = true,
      )
    )

    val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    view.draw(canvas)

    view.applyState(SnowfallState(config = SnowfallConfig(enabled = false), isScreenActive = false))
  }

  @Test
  fun seasonalScheduleIsActiveThroughWinterAndNewYearOnly() {
    assertTrue(SeasonalSchedule.isWinterSnowfallDefaultActive(LocalDate.of(2026, 12, 28)))
    assertTrue(SeasonalSchedule.isWinterSnowfallDefaultActive(LocalDate.of(2027, 1, 1)))
    assertTrue(SeasonalSchedule.isWinterSnowfallDefaultActive(LocalDate.of(2027, 2, 28)))
    assertFalse(SeasonalSchedule.isWinterSnowfallDefaultActive(LocalDate.of(2027, 3, 1)))
    assertFalse(SeasonalSchedule.isWinterSnowfallDefaultActive(LocalDate.of(2026, 7, 15)))
  }

  @Test
  fun capsuleDriftIsCappedAndRollingSnowballGrowsWithinMaxLimit() {
    val manager = CapsuleSnowManager()
    val density = 2f
    val capsule =
      CapsuleBounds(
        id = "nav_capsule",
        left = 100f,
        top = 1700f,
        right = 900f,
        bottom = 1840f,
        cornerRadiusPx = 70f,
      )
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density)
    val drift = manager.drifts["nav_capsule"]!!
    val maxCapPx = CapsuleSnowManager.MAX_DRIFT_HEIGHT_DP * density

    // Snowflake outside capsule bounds must NOT accumulate anywhere on screen bottom.
    val outsideFlake =
      Snowflake(
        x = 40f,
        y = 1700f,
        radiusPx = 4f,
        baseSpeedPxPerSec = 80f,
        driftPxPerSec = 0f,
        oscillationAmplitudePx = 0f,
        oscillationFrequencyRadPerSec = 1f,
        oscillationPhaseRad = 0f,
        opacity = 0.8f,
        colorRgb = 0xFFFFFF,
        layer = SnowflakeLayer.MEDIUM,
      )
    assertFalse(manager.tryAccumulateFlake(outsideFlake, density))

    // Empty capsule rim spot does not claim touches.
    assertFalse(manager.canInteractAt("nav_capsule", 500f, 1695f, density))

    // Fill drift across the capsule span and confirm strict height cap.
    for (x in 160..840 step 20) {
      repeat(20) {
        drift.depositAtX(x.toFloat(), amountPx = 3f, maxCapPx = maxCapPx)
      }
    }
    assertTrue(drift.bins.max() <= maxCapPx + 0.01f)
    assertTrue(manager.canInteractAt("nav_capsule", 220f, 1695f, density))

    // Roll a snowball across the drift: it should grow, strictly bounded by MAX_SNOWBALL_RADIUS_DP.
    val ballId = manager.beginDrag("nav_capsule", 200f, 1695f, density)
    assertNotNull(ballId)
    val ball = drift.snowballs.first { it.id == ballId }
    val initialRadius = ball.radiusPx
    repeat(30) {
      manager.updateDrag("nav_capsule", ballId!!, dragDeltaXPx = 18f, dragDeltaYPx = 0f, density = density)
    }
    assertTrue("Rolling across snow drift should grow the snowball", ball.radiusPx > initialRadius)
    assertTrue(
      "Snowball radius must stay capped",
      ball.radiusPx <= CapsuleSnowManager.MAX_SNOWBALL_RADIUS_DP * density + 0.01f,
    )
    manager.endDrag("nav_capsule", ballId!!, density)
  }

  @Test
  fun snowballCanBeCarriedIn2DAndManuallyStackedIntoSnowman() {
    val manager = CapsuleSnowManager()
    val density = 2f
    val capsule =
      CapsuleBounds(
        id = "nav_capsule",
        left = 100f,
        top = 1700f,
        right = 900f,
        bottom = 1840f,
        cornerRadiusPx = 70f,
      )
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density)
    val drift = manager.drifts["nav_capsule"]!!
    val maxCapPx = CapsuleSnowManager.MAX_DRIFT_HEIGHT_DP * density

    repeat(10) {
      drift.depositAtX(260f, amountPx = 3f, maxCapPx = maxCapPx)
      drift.depositAtX(640f, amountPx = 3f, maxCapPx = maxCapPx)
    }

    // Create two separate snowballs via tap.
    assertTrue(manager.onTap("nav_capsule", 260f, 1695f, density))
    assertTrue(manager.onTap("nav_capsule", 640f, 1695f, density))
    assertEquals(2, drift.snowballs.size)

    // Tapping the second snowball does NOT auto-merge it onto the first snowball.
    val secondX = drift.xForRatio(drift.snowballs[1].xRatio)
    assertTrue(manager.onTap("nav_capsule", secondX, 1695f, density))
    assertEquals(2, drift.snowballs.size)
    assertEquals(0, drift.snowmen.size)

    // Lift second snowball up into 2D space and drop it in empty space -> settles back with gravity.
    val carriedId = manager.beginDrag("nav_capsule", secondX, 1695f, density)!!
    val carriedBall = drift.snowballs.first { it.id == carriedId }
    manager.updateDrag("nav_capsule", carriedId, dragDeltaXPx = -40f, dragDeltaYPx = -50f, density = density)
    assertTrue(carriedBall.isCarried)
    assertTrue(carriedBall.yOffsetPx < 0f)
    manager.endDrag("nav_capsule", carriedId, density)
    assertEquals(2, drift.snowballs.size)
    repeat(30) { manager.step(dtSeconds = 0.03f, density = density) }
    assertEquals(0f, carriedBall.yOffsetPx, 0.01f)

    // Now carry second snowball directly onto the first snowball -> stacks into 2-ball Snowman!
    val (x1, y1) = manager.snowballCenter(drift, drift.snowballs[0])
    val (x2, y2) = manager.snowballCenter(drift, carriedBall)
    val regrabId = manager.beginDrag("nav_capsule", x2, y2, density)!!
    manager.updateDrag("nav_capsule", regrabId, dragDeltaXPx = x1 - x2, dragDeltaYPx = y1 - y2, density = density)
    manager.endDrag("nav_capsule", regrabId, density)
    assertEquals(0, drift.snowballs.size)
    assertEquals(1, drift.snowmen.size)
    assertEquals(2, drift.snowmen.first().stage)

    // Create a 3rd snowball, carry and drop it onto the 2-ball Snowman -> upgrades to stage 3.
    repeat(10) { drift.depositAtX(550f, amountPx = 3f, maxCapPx = maxCapPx) }
    assertTrue(manager.onTap("nav_capsule", 550f, 1695f, density))
    assertEquals(1, drift.snowballs.size)
    val third = drift.snowballs.first()
    val (x3, y3) = manager.snowballCenter(drift, third)
    val manX = drift.xForRatio(drift.snowmen.first().xRatio)
    val thirdId = manager.beginDrag("nav_capsule", x3, y3, density)!!
    manager.updateDrag(
      "nav_capsule",
      thirdId,
      dragDeltaXPx = manX - x3,
      dragDeltaYPx = (drift.bounds.top - 20f) - y3,
      density = density,
    )
    manager.endDrag("nav_capsule", thirdId, density)
    assertEquals(0, drift.snowballs.size)
    assertEquals(1, drift.snowmen.size)
    assertEquals(3, drift.snowmen.first().stage)

    // Tapping the Snowman triggers a cheerful hop.
    assertTrue(manager.onTap("nav_capsule", manX, 1695f, density))
    assertTrue(drift.snowmen.first().hopVelocityPxPerSec > 0f)
  }

  @Test
  fun emptyCapsuleHasZeroDriftAndCurvedShouldersFollowPillContour() {
    val capsule =
      CapsuleBounds(
        id = "nav_capsule",
        left = 100f,
        top = 1700f,
        right = 900f,
        bottom = 1828f,
        cornerRadiusPx = 64f,
      )
    val drift = CapsuleSnowDrift(capsule)

    // Initially empty: no visible bins and no interactive snow.
    assertTrue(drift.bins.all { it == 0f })
    assertFalse(drift.hasAnyInteractiveSnow())

    // Flat middle matches capsule top; left/right shoulders follow rounded arc downward.
    assertEquals(1700f, drift.surfaceYAtX(500f), 0.01f)
    val leftShoulderY = drift.surfaceYAtX(125f)
    val rightShoulderY = drift.surfaceYAtX(875f)
    assertTrue("Left curved shoulder should dip below capsule top", leftShoulderY > 1700f)
    assertEquals(leftShoulderY, rightShoulderY, 0.01f)

    // Flakes must reach the curved shoulder surface (not stop at flat bounds.top above empty air).
    val manager = CapsuleSnowManager()
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density = 2f)
    val highShoulderFlake =
      Snowflake(
        x = 125f,
        y = 1700f,
        radiusPx = 2f,
        baseSpeedPxPerSec = 80f,
        driftPxPerSec = 0f,
        oscillationAmplitudePx = 0f,
        oscillationFrequencyRadPerSec = 1f,
        oscillationPhaseRad = 0f,
        opacity = 0.8f,
        colorRgb = 0xFFFFFF,
        layer = SnowflakeLayer.SMALL,
      )
    assertFalse(
      "Flake above curved corner should still fall until reaching curved surface",
      manager.tryAccumulateFlake(highShoulderFlake, density = 2f),
    )
    highShoulderFlake.y = leftShoulderY + 1f
    assertTrue(
      "Flake touching curved corner contour should accumulate",
      manager.tryAccumulateFlake(highShoulderFlake, density = 2f),
    )

    // When capsules are hidden (e.g. inside Settings), SnowfallRenderer still renders falling snow
    // cleanly without stepping or accumulating capsule snow.
    manager.drifts["nav_capsule"]!!.clear()
    val renderer = SnowfallRenderer()
    renderer.attachCapsuleManager(manager)
    renderer.applyState(
      SnowfallState(
        config = SnowfallConfig(enabled = true, particleCount = 60, fallingSpeedMultiplier = 2.0f),
        isScreenActive = true,
        isCapsulesVisible = false,
        capsules = mapOf("nav_capsule" to capsule),
      ),
      density = 2f,
    )
    repeat(30) {
      renderer.step(dtSeconds = 0.05f, widthPx = 1000f, heightPx = 1900f, density = 2f)
    }
    val settingsBitmap = Bitmap.createBitmap(1000, 1900, Bitmap.Config.ARGB_8888)
    renderer.draw(Canvas(settingsBitmap), 1000f, 1900f, density = 2f)
    assertTrue(
      "Capsule drift must stay empty while inside Settings (isCapsulesVisible = false)",
      manager.drifts["nav_capsule"]!!.bins.all { it == 0f },
    )
  }
}
