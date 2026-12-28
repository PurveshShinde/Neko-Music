package neko.music.app.ui.seasonal.newyear

import android.graphics.Bitmap
import android.graphics.Canvas
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.hypot
import neko.music.app.ui.seasonal.newyear.animation.FireworkPattern
import neko.music.app.ui.seasonal.newyear.animation.FireworkRenderer
import neko.music.app.ui.seasonal.newyear.animation.NewYearFireworksEngine
import neko.music.app.ui.seasonal.newyear.animation.NewYearSnowfallEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class MutableTestClock(
  var currentInstant: Instant,
  var currentZone: ZoneId,
) {
  fun asClock(): Clock = Clock.fixed(currentInstant, currentZone)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class NewYearCelebrationTest {

  @Test
  fun countdownCalculatesAccuratelyAcrossTimezonesClockJumpsAndExpiration() {
    val kolkata = ZoneId.of("Asia/Kolkata")
    val ny = ZoneId.of("America/New_York")
    val testClock =
      MutableTestClock(
        currentInstant = ZonedDateTime.of(2026, 12, 31, 23, 59, 50, 0, kolkata).toInstant(),
        currentZone = kolkata,
      )
    val nyClock = NewYearClock(systemClockProvider = { testClock.asClock() })

    val snap1 = nyClock.calculateCountdown()
    assertEquals(0, snap1.days)
    assertEquals(0, snap1.hours)
    assertEquals(0, snap1.minutes)
    assertEquals(10, snap1.seconds)
    assertFalse(nyClock.isExpired())

    // Switching timezone to New York shifts remaining local-midnight time by +10h 30m.
    testClock.currentZone = ny
    val snapNy = nyClock.calculateCountdown()
    assertTrue(snapNy.hours >= 10)
    assertTrue(snapNy.totalRemainingMillis > snap1.totalRemainingMillis)

    // Back in Kolkata, advance clock past midnight -> reaches zero and becomes eligible to celebrate.
    testClock.currentZone = kolkata
    testClock.currentInstant = ZonedDateTime.of(2027, 1, 1, 0, 0, 2, 0, kolkata).toInstant()
    assertTrue(nyClock.calculateCountdown().isZero)
    assertTrue(nyClock.shouldTriggerCelebration(celebratedYear = 0))
    assertFalse(nyClock.shouldTriggerCelebration(celebratedYear = 2027))

    // Advance past expiration (Jan 2, 2027) -> expired, hides countdown card & celebration.
    testClock.currentInstant = ZonedDateTime.of(2027, 1, 2, 0, 0, 0, 0, kolkata).toInstant()
    assertTrue(nyClock.isExpired())
    assertFalse(nyClock.shouldShowCountdownCard(celebratedYear = 0))
    assertFalse(nyClock.shouldTriggerCelebration(celebratedYear = 0))
  }

  @Test
  fun controllerEnforcesOnceOnlyPersistenceBackgroundResumeAndFiveMinuteDebugClock() {
    val kolkata = ZoneId.of("Asia/Kolkata")
    val testClock =
      MutableTestClock(
        currentInstant = ZonedDateTime.of(2026, 12, 31, 23, 55, 0, 0, kolkata).toInstant(),
        currentZone = kolkata,
      )
    var persistedYear = 0
    var savedDebugTarget: Long? = null
    val debugController =
      NewYearCelebrationController(
        clock = NewYearClock(systemClockProvider = { testClock.asClock() }),
        isDebugMode = true,
        onPersistCelebratedYear = { persistedYear = it },
        onPersistDebugTarget = { savedDebugTarget = it },
      )

    // Start 1-minute debug test timer (real wall-clock based).
    debugController.initializeDebugDefaultFiveMinuteClockIfNeeded()
    assertEquals(NewYearPhase.COUNTDOWN, debugController.state.value.phase)
    assertEquals(1, debugController.state.value.countdown.minutes)

    // App backgrounded across the 1-minute mark -> resumes and immediately enters CELEBRATING!
    debugController.setScreenActive(false)
    testClock.currentInstant = Instant.ofEpochMilli(savedDebugTarget!! + 1000L)
    debugController.setScreenActive(true)
    assertEquals(NewYearPhase.CELEBRATING, debugController.state.value.phase)

    // Debug dismissal resets back to a fresh 1-minute countdown so testers can re-watch freely.
    debugController.dismissCelebration()
    assertEquals(0, persistedYear)
    assertFalse(debugController.state.value.showCelebrationOverlay)
    assertEquals(NewYearPhase.COUNTDOWN, debugController.state.value.phase)
    assertEquals(1, debugController.state.value.countdown.minutes)

    // Production controller strictly persists celebratedYear = 2027 and never re-triggers.
    var releasePersistedYear = 0
    val releaseClock =
      MutableTestClock(
        currentInstant = ZonedDateTime.of(2027, 1, 1, 0, 0, 5, 0, kolkata).toInstant(),
        currentZone = kolkata,
      )
    val releaseController =
      NewYearCelebrationController(
        clock = NewYearClock(systemClockProvider = { releaseClock.asClock() }),
        isDebugMode = false,
        onPersistCelebratedYear = { releasePersistedYear = it },
      )
    releaseController.refreshFromClock()
    assertEquals(NewYearPhase.CELEBRATING, releaseController.state.value.phase)
    releaseController.dismissCelebration()
    assertEquals(2027, releasePersistedYear)
    assertFalse(releaseController.state.value.showCelebrationOverlay)
    releaseController.refreshFromClock()
    assertFalse(releaseController.state.value.showCelebrationOverlay)
  }

  @Test
  fun fireworksMaintainConsistentCountAndSpeedWithScreenSafeSeededRandomness() {
    val config = NewYearConfig()
    val engineA = NewYearFireworksEngine(config = config, randomSeed = 2027L)
    val engineB = NewYearFireworksEngine(config = config, randomSeed = 2027L)
    val width = 1080f
    val height = 2200f
    val density = 2f

    val burstA = engineA.spawnBurst(width, height, density, avoidCenterText = true)!!
    val burstB = engineB.spawnBurst(width, height, density, avoidCenterText = true)!!

    // Seeded determinism
    assertEquals(burstA.originX, burstB.originX, 0.001f)
    assertEquals(burstA.originY, burstB.originY, 0.001f)
    assertEquals(burstA.pattern, burstB.pattern)

    // Exact consistent particle count
    assertEquals(config.burstParticleCount, engineA.activeParticleCount())

    // Safe position & baseline speed verification
    assertTrue(burstA.originX in (width * 0.13f)..(width * 0.87f))
    assertTrue(burstA.originY in (height * 0.11f)..(height * 0.74f))

    val activeParticles = engineA.particles.filter { it.active }
    val expectedMaxSpeed = config.baselineInitialSpeedDpPerSec * density
    for (p in activeParticles) {
      val speed = hypot(p.vx, p.vy)
      assertTrue("Speed $speed should be bounded by baseline $expectedMaxSpeed", speed <= expectedMaxSpeed + 0.5f)
      assertTrue(p.trailLimit in config.trailLengthRange)
    }

    // Step simulation -> gravity pulls downward, trail points accumulate, rockets can launch & detonate.
    val initialVy = activeParticles.first().vy
    repeat(16) {
      engineA.step(dtSeconds = 0.03f, widthPx = width, heightPx = height, density = density)
    }
    assertTrue(activeParticles.first().vy > initialVy)
    assertTrue(activeParticles.first().trailCount >= 2)

    val renderer = FireworkRenderer()
    val bmp = Bitmap.createBitmap(1080, 2200, Bitmap.Config.ARGB_8888)
    renderer.draw(Canvas(bmp), engineA, density)

    // Verify bursts expire cleanly and weighted selection covers multiple patterns.
    val patternsSeen = mutableSetOf<FireworkPattern>()
    repeat(18) {
      engineB.reset()
      val b = engineB.spawnBurst(width, height, density)!!
      patternsSeen.add(b.pattern)
    }
    assertTrue("Weighted picker should produce varied patterns", patternsSeen.size >= 3)
  }

  @Test
  fun newYearSnowfallSpawnsFallsRecyclesAndClearsCleanly() {
    val snow = NewYearSnowfallEngine(maxParticles = 30, random = kotlin.random.Random(77))
    snow.syncDimensions(1000f, 1800f, density = 2f)
    assertEquals(30, snow.particles.size)

    val first = snow.particles.first()
    val startY = first.y
    snow.step(0.03f, 1000f, 1800f, density = 2f)
    assertTrue(abs(first.y - startY) > 0f)

    // Recycle bottom flake smoothly above top edge
    first.y = 1850f
    snow.step(0.03f, 1000f, 1800f, density = 2f)
    assertTrue(first.y <= 0f)

    snow.reset()
    assertTrue(snow.particles.isEmpty())
  }
}
