package neko.music.app.ui.seasonal

import java.time.LocalDate
import java.time.Month

/**
 * Date rules for seasonal visual effects.
 * Future seasonal tabs (Spring, Summer, Autumn) can plug into this schedule without altering rendering code.
 */
object SeasonalSchedule {
  /**
   * Winter snowfall is active by default from December through the end of February
   * (covering Christmas, New Year, and the winter season) unless the user overrides it in Settings.
   */
  fun isWinterSnowfallDefaultActive(date: LocalDate = LocalDate.now()): Boolean =
    date.month == Month.DECEMBER || date.month == Month.JANUARY || date.month == Month.FEBRUARY
}
