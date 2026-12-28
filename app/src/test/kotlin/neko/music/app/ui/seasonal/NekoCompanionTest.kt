package neko.music.app.ui.seasonal.companion

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.abs
import kotlin.random.Random
import neko.music.app.constants.CatCompanionVariant
import neko.music.app.ui.seasonal.CapsuleBounds
import neko.music.app.ui.seasonal.CapsuleSnowManager
import neko.music.app.ui.seasonal.SnowfallConfig
import neko.music.app.ui.seasonal.SnowfallController
import neko.music.app.ui.seasonal.SnowfallRenderer
import neko.music.app.ui.seasonal.SnowfallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class NekoCompanionTest {

  @Test
  fun characterSelectionVariantsPersistSafelyAndAreIndependentOfSnowfall() {
    assertEquals(4, CatAppearanceCatalog.selectableVariants.size)
    assertEquals("Luna", CatAppearanceCatalog.WHITE_FLUFFY.displayName)

    assertEquals(CatCompanionVariant.ORANGE_TABBY, CatCompanionVariant.fromStorage("orange_tabby"))
    assertEquals(CatCompanionVariant.WHITE_FLUFFY, CatCompanionVariant.fromStorage("WHITE_FLUFFY"))
    assertEquals(CatCompanionVariant.BLACK_TUXEDO, CatCompanionVariant.fromStorage("black_tuxedo"))
    assertEquals(CatCompanionVariant.GREY_CAT, CatCompanionVariant.fromStorage("grey_cat"))
    assertEquals(CatCompanionVariant.NONE, CatCompanionVariant.fromStorage(null))
    assertEquals(CatCompanionVariant.NONE, CatCompanionVariant.fromStorage("invalid_cat"))
    assertNull(CatAppearanceCatalog.forVariant(CatCompanionVariant.NONE))

    // Cat runs cleanly even with Snowfall disabled, and disabling cat stops only the cat.
    val controller = SnowfallController()
    controller.setScreenActive(true)
    controller.setEnabled(false)
    controller.setCatVariant(CatCompanionVariant.WHITE_FLUFFY)
    assertTrue(controller.state.value.isCatEnabled)
    assertFalse(controller.state.value.config.enabled)
    assertTrue(controller.state.value.isAnimating)

    controller.setCatVariant(CatCompanionVariant.NONE)
    assertFalse(controller.state.value.isCatEnabled)
    assertFalse(controller.state.value.isAnimating)
  }

  @Test
  fun catDetectsCompletedSnowmanApproachesDestroysAtImpactFrameAndLeavesEvidence() {
    val manager = CapsuleSnowManager()
    val density = 2f
    val capsule =
      CapsuleBounds(
        id = "nav_capsule",
        left = 100f,
        top = 1700f,
        right = 900f,
        bottom = 1828f,
        cornerRadiusPx = 64f,
      )
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density)
    val drift = manager.drifts["nav_capsule"]!!
    val maxCap = CapsuleSnowManager.MAX_DRIFT_HEIGHT_DP * density

    // Deposit snow & create two separate snowballs -> incomplete (no snowman yet).
    repeat(10) {
      drift.depositAtX(350f, 3f, maxCap)
      drift.depositAtX(680f, 3f, maxCap)
    }
    assertTrue(manager.onTap("nav_capsule", 350f, 1695f, density))
    assertTrue(manager.onTap("nav_capsule", 680f, 1695f, density))
    assertEquals(0, drift.snowmen.size)

    val engine = NekoCompanionEngine(Random(9))
    engine.setVariant(CatCompanionVariant.ORANGE_TABBY)
    repeat(20) { engine.step(0.05f, manager, density) }
    // Incomplete snowballs must NOT be destroyed or treated as a snowman.
    assertEquals(2, drift.snowballs.size)
    assertFalse(
      engine.state == CatState.APPROACHING ||
        engine.state == CatState.PAW_SWIPE ||
        engine.state == CatState.SNOWMAN_BREAK
    )

    // Stack snowball 2 onto snowball 1 -> creates completed Snowman!
    val (x1, y1) = manager.snowballCenter(drift, drift.snowballs[0])
    val (x2, y2) = manager.snowballCenter(drift, drift.snowballs[1])
    val dragId = manager.beginDrag("nav_capsule", x2, y2, density)!!
    manager.updateDrag("nav_capsule", dragId, x1 - x2, y1 - y2, density)
    manager.endDrag("nav_capsule", dragId, density)
    assertEquals(1, drift.snowmen.size)
    assertEquals(0, drift.snowballs.size)

    var sawSpotting = false
    var sawApproaching = false
    var sawInspecting = false
    var sawWindup = false
    var sawSwipeBeforeDestruction = false
    var sawInnocent = false

    // Step animation until snowman destruction + innocent reaction complete.
    repeat(240) {
      engine.step(0.04f, manager, density)
      manager.step(0.04f, density)
      when (engine.state) {
        CatState.SPOTTING_SNOWMAN -> sawSpotting = true
        CatState.APPROACHING -> sawApproaching = true
        CatState.INSPECTING -> sawInspecting = true
        CatState.WINDUP -> sawWindup = true
        CatState.PAW_SWIPE -> {
          if (drift.snowmen.isNotEmpty()) sawSwipeBeforeDestruction = true
        }
        CatState.INNOCENT_REACTION -> sawInnocent = true
        else -> Unit
      }
    }

    assertTrue(sawSpotting)
    assertTrue(sawApproaching)
    assertTrue(sawInspecting)
    assertTrue(sawWindup)
    assertTrue("Snowman must only break after entering PAW_SWIPE and reaching impact", sawSwipeBeforeDestruction)
    assertTrue(sawInnocent)
    assertEquals(0, drift.snowmen.size)

    // Destruction preserves snowballs (never loses them) AND leaves a remnant snow pile as evidence!
    assertTrue("Scattered snowballs must survive destruction", drift.snowballs.size >= 2)
    assertTrue("Remnant pile must remain as evidence", drift.remnants.isNotEmpty())
    assertTrue(drift.remnants.first().hasCarrot)

    // Ensure user can still build a second snowman afterwards and cat reacts again!
    val s0 = drift.snowballs[0]
    val s1 = drift.snowballs[1]
    val (sx0, sy0) = manager.snowballCenter(drift, s0)
    val (sx1, sy1) = manager.snowballCenter(drift, s1)
    val rebuildDrag = manager.beginDrag("nav_capsule", sx1, sy1, density)!!
    manager.updateDrag("nav_capsule", rebuildDrag, sx0 - sx1, sy0 - sy1, density)
    manager.endDrag("nav_capsule", rebuildDrag, density)
    assertEquals(1, drift.snowmen.size)

    repeat(10) { engine.step(0.04f, manager, density) }
    assertTrue(
      engine.state == CatState.SPOTTING_SNOWMAN ||
        engine.state == CatState.APPROACHING ||
        engine.state == CatState.INSPECTING
    )
  }

  @Test
  fun catCancelsCleanlyIfTargetRemovedOrScreenDeactivatesAndLeapsAcrossCapsules() {
    val manager = CapsuleSnowManager()
    val density = 2f
    val navCap = CapsuleBounds("nav_capsule", 100f, 1720f, 900f, 1848f, 64f)
    val playerCap = CapsuleBounds("mini_player_capsule", 100f, 1560f, 900f, 1688f, 64f)
    manager.updateCapsules(mapOf("nav_capsule" to navCap, "mini_player_capsule" to playerCap), density)

    val engine = NekoCompanionEngine(Random(3))
    engine.setVariant(CatCompanionVariant.BLACK_TUXEDO)
    engine.step(0.04f, manager, density)
    // Multi-capsule evaluation selects mini_player_capsule when both are present.
    assertEquals("mini_player_capsule", engine.activeCapsuleId)

    // Build a snowman on nav_capsule (a different capsule!) -> cat should spot & leap down to it!
    val navDrift = manager.drifts["nav_capsule"]!!
    repeat(10) {
      navDrift.depositAtX(300f, 3f, 9f)
      navDrift.depositAtX(600f, 3f, 9f)
    }
    manager.onTap("nav_capsule", 300f, 1715f, density)
    manager.onTap("nav_capsule", 600f, 1715f, density)
    val (bx0, by0) = manager.snowballCenter(navDrift, navDrift.snowballs[0])
    val (bx1, by1) = manager.snowballCenter(navDrift, navDrift.snowballs[1])
    val id = manager.beginDrag("nav_capsule", bx1, by1, density)!!
    manager.updateDrag("nav_capsule", id, bx0 - bx1, by0 - by1, density)
    manager.endDrag("nav_capsule", id, density)

    var sawLeap = false
    repeat(60) {
      engine.step(0.04f, manager, density)
      if (engine.state == CatState.LEAPING) sawLeap = true
    }
    assertTrue("Cat should leap between capsules to reach snowman", sawLeap)
    assertEquals("nav_capsule", engine.activeCapsuleId)

    // Navigating away / cancelling mid-action resets cleanly to IDLE without stuck swipe state.
    engine.resetTransientState(clearPosition = false)
    assertEquals(CatState.IDLE, engine.state)
    assertEquals(0f, engine.leapOffsetY, 0.001f)
  }

  @Test
  fun allFourCatAppearancesRenderCleanlyOnLightAndDarkThemes() {
    val renderer = SnowfallRenderer()
    val manager = CapsuleSnowManager()
    val catEngine = NekoCompanionEngine(Random(1))
    val capsule = CapsuleBounds("nav_capsule", 80f, 1600f, 920f, 1728f, 64f)
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density = 2f)
    manager.drifts["nav_capsule"]!!.depositAtX(500f, 6f, 9f)

    renderer.attachCapsuleManager(manager)
    renderer.attachCatEngine(catEngine)

    for (variant in CatAppearanceCatalog.selectableVariants.map { it.variant }) {
      for (isDark in listOf(true, false)) {
        catEngine.setVariant(variant)
        renderer.applyState(
          SnowfallState(
            config = SnowfallConfig(enabled = true, particleCount = 30),
            catVariant = variant,
            isDarkTheme = isDark,
            isScreenActive = true,
            isCapsulesVisible = true,
            capsules = mapOf("nav_capsule" to capsule),
          ),
          density = 2f,
        )
        renderer.step(0.03f, 1000f, 1800f, density = 2f)
        val bmp = Bitmap.createBitmap(1000, 1800, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(bmp), 1000f, 1800f, density = 2f)
        assertNotNull(CatAppearanceCatalog.forVariant(variant))
        assertTrue(abs(catEngine.xRatio) <= 1f)
      }
    }
  }

  @Test
  fun eachCatHasDistinctPersonalityProfileAndExhibitsCharacteristicIdleBehaviours() {
    val tabby = CatPersonalityCatalog.forVariant(CatCompanionVariant.ORANGE_TABBY)
    val luna = CatPersonalityCatalog.forVariant(CatCompanionVariant.WHITE_FLUFFY)
    val tuxedo = CatPersonalityCatalog.forVariant(CatCompanionVariant.BLACK_TUXEDO)
    val grey = CatPersonalityCatalog.forVariant(CatCompanionVariant.GREY_CAT)

    assertTrue(tabby.tailSpeedScale > luna.tailSpeedScale)
    assertTrue(tabby.flakePlayChance > grey.flakePlayChance)
    assertTrue(luna.blinkDurationSec > tabby.blinkDurationSec)
    assertTrue(tuxedo.inspectDurationSec > tabby.inspectDurationSec)
    assertTrue(grey.sleepTimeoutSec < tabby.sleepTimeoutSec)
    assertTrue(grey.yawnWeight > tabby.yawnWeight)

    val manager = CapsuleSnowManager()
    val capsule = CapsuleBounds("nav_capsule", 80f, 1600f, 920f, 1728f, 64f)
    manager.updateCapsules(mapOf("nav_capsule" to capsule), density = 2f)

    for (variant in CatAppearanceCatalog.selectableVariants.map { it.variant }) {
      val engine = NekoCompanionEngine(Random(42))
      engine.setVariant(variant)
      repeat(400) {
        engine.step(0.05f, manager, density = 2f)
        assertFalse(engine.pose.bodyBobNormY.isNaN())
        assertFalse(engine.pose.headTiltRad.isNaN())
        assertFalse(engine.pose.tailSpringOffset.isNaN())
      }
    }
  }
}
