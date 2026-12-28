package neko.music.app.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverFlowAndProgressTest {

  @Test
  fun squigglyProgressMathMaintainsAccurateMonotonicAndIndeterminateStates() {
    assertEquals(0f, SquigglyProgressMath.sanitizeDeterminateProgress(Float.NaN), 0.0001f)
    assertEquals(0f, SquigglyProgressMath.sanitizeDeterminateProgress(-0.4f), 0.0001f)
    assertEquals(1f, SquigglyProgressMath.sanitizeDeterminateProgress(1.5f), 0.0001f)
    assertEquals(0.42f, SquigglyProgressMath.sanitizeDeterminateProgress(0.42f), 0.0001f)

    // Never fabricates a percentage when server doesn't report Content-Length (-1f / null).
    assertNull(SquigglyProgressMath.monotonicUpdate(previous = null, incoming = -1f))
    assertNull(SquigglyProgressMath.monotonicUpdate(previous = 0.3f, incoming = null))

    // Moves monotonically forward without jittering backwards.
    val p1 = SquigglyProgressMath.monotonicUpdate(null, 0.25f)!!
    assertEquals(0.25f, p1, 0.0001f)
    val p2 = SquigglyProgressMath.monotonicUpdate(p1, 0.22f)!!
    assertEquals(0.25f, p2, 0.0001f)
    val p3 = SquigglyProgressMath.monotonicUpdate(p2, 0.68f)!!
    assertEquals(0.68f, p3, 0.0001f)

    // Indeterminate segment stays bounded within [0, 1].
    for (step in 0..20) {
      val (start, end) = SquigglyProgressMath.indeterminateSpan(step / 20f)
      assertTrue(start in 0f..1f)
      assertTrue(end in 0f..1f)
      assertTrue(end >= start)
    }
  }
}
