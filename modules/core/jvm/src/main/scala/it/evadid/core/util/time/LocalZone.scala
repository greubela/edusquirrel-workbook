package it.evadid.core.util.time

import java.time.{Instant, LocalDate, LocalDateTime, ZoneId, ZoneOffset}

/** The viewer's time zone: the JVM's zone rules. */
object LocalZone {
  /** The viewer's date today. */
  def today(): LocalDate = LocalDate.now()

  def offsetAt(instant: Instant): ZoneOffset = ZoneId.systemDefault().getRules.getOffset(instant)

  def instantOf(local: LocalDateTime): Instant = local.atZone(ZoneId.systemDefault()).toInstant
}
