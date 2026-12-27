package it.evadid.workbook.history.events

import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.model.InteractionEntry

import java.time.Instant

/** Client identities survive serialization and retries; timestamps never determine identity.
  * Events are immutable, so adding an equal event is a no-op and a different event under a known ID is rejected.
  *
  * Every event here is complete ([[InteractionEvents.missingField]]): this is the one guard through which events enter
  * a history, so nothing derived from one (cleanup, answers, navigation, storing, rendering) reads a missing field.
  * Only events that enter are checked ([[InteractionEvents.apply]], [[updated]]); a selection ([[selecting]]) holds
  * checked events, so that a change costs no check of the whole history.
  */
case class InteractionEvents[F <: InteractionFormat] private(values: Set[InteractionEvent[F]]) {
  lazy val ids: Set[EventId] = values.map(_.eventId)

  /** These events and `event`, which is checked before a set compares it. */
  def updated(event: InteractionEvent[F]): InteractionEvents[F] = {
    InteractionEvents.requireComplete(event)
    if values(event) then this
    else {
      require(!values.exists(_.eventId == event.eventId), "Interaction events are immutable: different events share an eventId")
      new InteractionEvents(values + event)
    }
  }

  /** The events `keep` selects; this where it keeps them all. */
  def selecting(keep: InteractionEvent[F] => Boolean): InteractionEvents[F] = {
    val kept = values.filter(keep)
    if kept.size == values.size then this else new InteractionEvents(kept)
  }

  lazy val timestampLastChanged: Option[Instant] = values.map(_.timestamp).maxOption
}

object InteractionEvents {
  /** The events tied for the latest timestamp (empty for no events). */
  def latestTies[E <: InteractionEvent[?]](events: Set[E]): Set[E] =
    events.map(_.timestamp).maxOption.fold(Set.empty[E])(latest => events.filter(_.timestamp == latest))

  /** `values`, each checked ([[requireComplete]]) and with its own ID. */
  def apply[F <: InteractionFormat](values: Set[InteractionEvent[F]]): InteractionEvents[F] = {
    values.foreach(requireComplete)
    val events = new InteractionEvents(values)
    require(events.ids.size == values.size, "Interaction events are immutable: different events share an eventId")
    events
  }

  def empty[F <: InteractionFormat]: InteractionEvents[F] = InteractionEvents(Set.empty)

  /** The first field `event` misses, if any: the event itself, one of its fields, or a field of its answer or record
    * down to the record's outcome and failure (`null`, or `undefined` in the browser, as a decoder or a script can leave
    * them), named by its path. Fields are read only as values, never through a missing one: a development build of the
    * browser code fails fatally on that, and an optimized one on the next comparison (e.g. when a set holds the event).
    */
  def missingField(event: InteractionEvent[?]): Option[String] =
    if InteractionEntry.isMissing(event) then Some("the event")
    else (event: Any) match {
      case product: Product => missingIn(product, "", levels = 3)
      case _ => Some("its type")
    }

  /** The first missing field of `product` or of the products it holds, at most `levels` deep, as `prefix` and a path. */
  private def missingIn(product: Product, prefix: String, levels: Int): Option[String] =
    product.productElementNames.zip(product.productIterator).flatMap { (field, value) =>
      val name = prefix + field
      if InteractionEntry.isMissing(value) then Some(name)
      else value match {
        case Some(inner) => Option.when(InteractionEntry.isMissing(inner))(name)
        case _: Option[?] | _: Iterable[?] => None
        case nested: Product if levels > 1 => missingIn(nested, s"$name.", levels - 1)
        case _ => None
      }
    }.nextOption()

  /** Rejects an incomplete event ([[missingField]]) before anything reads it. */
  def requireComplete(event: InteractionEvent[?]): Unit =
    missingField(event).foreach(field => throw IllegalArgumentException(s"An interaction event misses $field"))
}
