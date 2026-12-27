package it.evadid.core.util.time

import java.time.{Instant, LocalDateTime, ZoneOffset}
import munit.FunSuite

class InfoUtilSpec extends FunSuite {
  test("logs show UTC; file names and human dates show the viewer's local time") {
    def localInstant(time: LocalDateTime) = LocalZone.instantOf(time)

    val fixed = LocalDateTime.of(2024, 2, 3, 4, 5, 6).toInstant(ZoneOffset.UTC)
    assertEquals(InfoUtil.datetimeFormattedForLog(fixed), "2024-02-03 04:05:06")
    assertEquals(InfoUtil.datetimeFormattedForLog(Some(fixed)), "2024-02-03 04:05:06")
    assertEquals(InfoUtil.datetimeFormattedForLog(None), "[no time]")
    val localFixed = localInstant(LocalDateTime.of(2024, 2, 3, 4, 5, 6))
    assertEquals(InfoUtil.datetimeFormattedForFilenames(localFixed), "2024-02-03_04-05-06")
    assertEquals(InfoUtil.downloadName("Würfel/Aufgabe 1", localFixed), "2024-02-03_04-05-06_Wuerfel_Aufgabe_1")
    assertEquals(Seq("Sudoku Löser (GdP1)", "  ?? ", "Æble/../x").map(InfoUtil.fileNameSafe), Seq("Sudoku_Loeser_GdP1", "project", "Aeble_x"))
    val now = InfoUtil.localDateTime(Instant.now())
    assertEquals(InfoUtil.datetimeFormattedForHumans(localInstant(now)), f"${now.getHour}%02d:${now.getMinute}%02d")
    val previousYear = now.minusYears(1).withMonth(2).withDayOfMonth(3).withHour(4).withMinute(5)
    assertEquals(InfoUtil.datetimeFormattedForHumans(localInstant(previousYear)), f"04:05 (03.02.${previousYear.getYear % 100}%02d)")
    val otherDay = now.withMonth(if (now.getMonthValue == 1) 2 else 1).withDayOfMonth(3).withHour(4).withMinute(5)
    assertEquals(InfoUtil.datetimeFormattedForHumans(localInstant(otherDay)), f"04:05 (03.${otherDay.getMonthValue}%02d)")
  }

  test("elapsed time counts whole minutes below an hour and whole hours below a day") {
    import InfoUtil.Elapsed.*
    val now = Instant.parse("2026-12-27T12:00:00Z")
    Seq(59L -> JustNow, 60L -> Minutes(1), 3599L -> Minutes(59), 3600L -> Hours(1), 86399L -> Hours(23), 86400L -> Earlier)
      .foreach((seconds, expected) => assertEquals(InfoUtil.elapsed(now.minusSeconds(seconds), now), expected))
  }
}
