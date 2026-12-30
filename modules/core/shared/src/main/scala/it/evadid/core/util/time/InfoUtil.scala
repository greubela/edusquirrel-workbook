package it.evadid.core.util.time

import java.time.{Instant, LocalDate, LocalDateTime, ZoneId, ZoneOffset}
import java.time.format.DateTimeFormatter
import scala.util.Try

object InfoUtil {
  /** `instant` in the viewer's zone ([[LocalZone]]), for display only; instants beyond the local range show as its bounds. */
  def localDateTime(instant: Instant): LocalDateTime =
    Try(LocalZone.offsetAt(instant)).fold(_ => bound(instant), localDateTime(instant, _))

  /** `instant` in `zone`; instants beyond the local range show as its bounds. */
  def localDateTime(instant: Instant, zone: ZoneId): LocalDateTime =
    Try(LocalDateTime.ofInstant(instant, zone)).getOrElse(bound(instant))

  private def bound(instant: Instant): LocalDateTime = if instant.isBefore(Instant.EPOCH) then LocalDateTime.MIN else LocalDateTime.MAX

  // Formatters are immutable and thread-safe. Parsing a pattern is costly, in Scala.js also because it
  // throws and catches exceptions internally, so each pattern is parsed once.
  private val filenameFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
  private val otherYearFormat = DateTimeFormatter.ofPattern("HH:mm (dd.MM.YY)")
  private val otherDayFormat = DateTimeFormatter.ofPattern("HH:mm (dd.MM)")
  private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
  private val logFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
  private val fullFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
  private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")

  def datetimeFormattedForLog(dateTime: Option[Instant]): String = dateTime.map(datetimeFormattedForLog).getOrElse("[no time]")

  /** `dateTime` in the viewer's local time. */
  def datetimeFormattedForFilenames(dateTime: Instant = Instant.now()): String = localDateTime(dateTime).format(filenameFormat)

  private val transliterations = Map('ä' -> "ae", 'ö' -> "oe", 'ü' -> "ue", 'Ä' -> "Ae", 'Ö' -> "Oe", 'Ü' -> "Ue", 'ß' -> "ss",
    'å' -> "aa", 'Å' -> "Aa", 'æ' -> "ae", 'Æ' -> "Ae", 'ø' -> "oe", 'Ø' -> "Oe")

  /** A file or folder name that unpacks the same everywhere: ASCII letters, digits, `-` and `_`. */
  def fileNameSafe(text: String): String = {
    val ascii = text.trim.flatMap(c => transliterations.getOrElse(c, c.toString))
    val cleaned = ascii.map(c => if (c.isLetterOrDigit && c < 128) || c == '-' || c == '_' then c else '_')
      .replaceAll("_+", "_").stripPrefix("_").stripSuffix("_")
    if cleaned.isEmpty then "project" else cleaned
  }

  /** The name of every download, without its extension: when it was made, then what it holds
    * (for example `2026-11-27_13-05-09_brick-task`).
    */
  def downloadName(subject: String, dateTime: Instant = Instant.now()): String =
    s"${datetimeFormattedForFilenames(dateTime)}_${fileNameSafe(subject)}"

  /** `dateTime` in the viewer's local time, shortened relative to today. */
  def datetimeFormattedForHumans(dateTime: Instant = Instant.now()): String = {
    val local = localDateTime(dateTime)
    val today = localDateTime(Instant.now())
    if (local.getYear != today.getYear) local.format(otherYearFormat)
    else if (local.toLocalDate != today.toLocalDate) local.format(otherDayFormat)
    else local.format(timeFormat)
  }

  /** Logs keep UTC. */
  def datetimeFormattedForLog(dateTime: Instant = Instant.now()): String = localDateTime(dateTime, ZoneOffset.UTC).format(logFormat)

  /** Date and time in full, in the viewer's local time (for example `27.12.2026 10:05`): mails, real and simulated (like
    * the scenario's own mails), lists and tooltips.
    */
  def datetimeFormattedInFull(dateTime: Instant = Instant.now()): String = localDateTime(dateTime).format(fullFormat)

  /** A calendar day in full (for example `27.12.2026`). */
  def dateFormattedInFull(date: LocalDate): String = date.format(dateFormat)


  /** How long before `now` something happened (`since`), as a reader counts it: under a minute, in whole minutes below
    * an hour, in whole hours below a day, otherwise earlier (and shown by its time).
    */
  def elapsed(since: Instant, now: Instant): Elapsed = {
    val seconds = java.time.Duration.between(since, now).getSeconds
    if seconds < 60 then Elapsed.JustNow
    else if seconds < 3600 then Elapsed.Minutes(seconds / 60)
    else if seconds < 86400 then Elapsed.Hours(seconds / 3600)
    else Elapsed.Earlier
  }

  /** See [[elapsed]]. */
  enum Elapsed {
    case JustNow
    case Minutes(count: Long)
    case Hours(count: Long)
    case Earlier
  }
}
