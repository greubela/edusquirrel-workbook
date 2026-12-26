package it.evadid.workbook.sync.model

import it.evadid.core.util.io.{JsonText, ParsingContext}
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.sync.EventSyncStrategy
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.{EventId, EventMetadata, InteractionEvent}
import it.evadid.workbook.sync.model.InteractionHistoryJson.WrittenEvent
import upickle.default.*
import scala.util.{Failure, Success, Try}
import scala.util.hashing.MurmurHash3

/** Self-describing transport and storage boundary; decoding never needs a workbook registry. The history is nested
  * as JSON, not as an escaped string.
  *
  * An envelope decodes its history once ([[toTyped]]). One the current codecs wrote
  * ([[InteractionHistoryJson.fromHistory]]) holds the history it was written from, and the envelopes derived from it
  * ([[merge]], [[selected]], [[only]]) keep its events' JSON and text, so that they encode and render only events new to them.
  * JSON read from elsewhere is written anew: it may hold data of the version deployed for the GdP course
  * ([[it.evadid.workbook.interactions.programming.GdpDeployedData]]).
  */
case class InteractionHistoryJson(format: InteractionFormat, historyJson: ujson.Value) derives ReadWriter {
  /** Computed once: the structural hash walks the whole JSON tree, and envelopes are kept in sets and maps (e.g.
    * [[HistoryInformation]]) on every synchronization. Envelopes are not changed after construction, so it stays valid.
    */
  override lazy val hashCode: Int = MurmurHash3.caseClassHash(this)

  /** The history read once by [[InteractionFormat.Codecs.readHistory]]: a malformed structure fails it, an
    * unreadable event is left out ([[unreadableEvents]]).
    */
  private lazy val read: InteractionFormat.ReadHistory[format.type] =
    ParsingContext(s"interaction history (${format.name})", historyJson.render()) {
      InteractionFormat.codecsFor[format.type](format).readHistory(historyJson)
    }

  /** The history, decoded once. */
  lazy val toTyped: InteractionHistory[format.type] = read.history

  /** The errors of the events reading left out, also of an envelope derived from this one ([[merge]], [[selected]],
    * [[only]], [[cleaned]]), so that the one who reads a record can report them; none once the storage read rule has
    * reported them ([[InteractionHistoryJson.readable]]). Those events are not sent, and a store that rewrites the
    * whole history drops them.
    */
  def unreadableEvents: Seq[Throwable] = read.unreadable

  /** This envelope, failing where it holds an unreadable event: a history sent to be stored must read completely, so
    * that a malformed request fails explicitly instead of storing less than was sent.
    */
  def requireReadable(): this.type = {
    unreadableEvents.headOption.foreach(error => throw IllegalArgumentException("The history to store holds an unreadable event", error))
    this
  }

  /** Reports each of the [[unreadableEvents]] of the history of `key` by `warn`. */
  def reportUnreadable(key: String, warn: (String, Throwable) => Unit): Unit =
    InteractionHistoryJson.reportUnreadable(key, unreadableEvents, warn)

  /** The events the current codecs wrote here, by ID: all of an envelope they wrote, none of one read. */
  private[model] def writtenEvents: Map[EventId, WrittenEvent] = Map.empty

  def typedAs[F <: InteractionFormat](expected: F): InteractionHistory[F] = {
    require(format == expected, s"History format ${format.name} does not match ${expected.name}")
    // The format singleton determines the history's type.
    toTyped.asInstanceOf[InteractionHistory[F]]
  }

  def eventIds: Set[EventId] = toTyped.events.ids

  /** Stored records merge additively; superseded DEFAULT and TEMPORARY answers do not accumulate. */
  def merge(other: InteractionHistoryJson): InteractionHistoryJson =
    InteractionHistoryJson.fromHistory(format, toTyped.mergeWith(other.typedAs(format)).cleanedHistory(),
      writtenEvents ++ other.writtenEvents, unreadableEvents ++ other.unreadableEvents)

  /** Without superseded DEFAULT and TEMPORARY answers ([[InteractionHistory.cleanedHistory]]); this envelope itself
    * where it holds none.
    */
  def cleaned: InteractionHistoryJson = {
    val history = toTyped
    val clean = history.cleanedHistory()
    if clean eq history then this else InteractionHistoryJson.fromHistory(format, clean, writtenEvents, unreadableEvents)
  }

  /** The strategy's selection of the events; this envelope itself where it selects every event of a history the
    * current codecs wrote.
    */
  def selected(strategy: EventSyncStrategy): InteractionHistoryJson = only(strategy, _ => true)

  /** The events of `ids`; this envelope itself where they are every event of a history the current codecs wrote. */
  def only(ids: EventId => Boolean): InteractionHistoryJson = only(EventSyncStrategy.SYNC_EVERYTHING, event => ids(event.eventId))

  private def only(strategy: EventSyncStrategy, keep: InteractionEvent[format.type] => Boolean): InteractionHistoryJson = {
    val history = toTyped
    val kept = history.cleanWithStrategy(strategy).events.selecting(keep)
    if kept.values.size == history.size && writtenEvents.size == kept.values.size then this
    else InteractionHistoryJson.fromHistory(format, history.copy(events = kept), writtenEvents, unreadableEvents)
  }

  /** Every event's [[EventMetadata]]. */
  def metadata: Seq[EventMetadata] = toTyped.events.values.toSeq.map(EventMetadata.of)

  def serialized: String = JsonText.write(this)

  /** Each readable event's JSON text by ID, as a store that keeps one record per event saves it ([[ofEvents]]). */
  def eventTexts: Seq[(EventId, String)] = writtenEvents match {
    case written if written.nonEmpty => written.toSeq.map((id, event) => id -> event.text)
    case _ =>
      val readable = eventIds
      historyJson("events")("values").arr.toSeq.flatMap(event =>
        Try(EventId(event("eventId").str)).toOption.filter(readable).map(_ -> JsonText.render(event)))
  }
}

object InteractionHistoryJson {
  /** What a store keeps of a sent history ([[storing]]): `record` holds the stored events it was given and the sent
    * ones, in the sent format; `kept` names the stored events among them. `replaced` is why the stored record could not
    * be read in the sent format, so that `record` holds the sent events alone and the store drops its record.
    * `skipped` holds the errors of the stored events that could not be read: they are not among `record` and `kept`.
    */
  final case class Storing(record: InteractionHistoryJson, kept: Set[EventId], replaced: Option[Throwable], skipped: Seq[Throwable]) {
    /** Reports by `warn` what of the stored record of `key` was not kept: the record or single events. */
    def report(key: String, warn: (String, Throwable) => Unit): Unit = {
      replaced.foreach(warn(s"Replaced the stored history of $key", _))
      reportUnreadable(key, skipped, warn)
    }
  }

  /** The one rule by which every store keeps a sent history. The format of `sent` is the workbook element's: it
    * decides and never changes. A stored record that cannot be read in it (it names another format, or it is
    * malformed) is replaced by `sent` ([[Storing.replaced]]). A stored event that cannot be read is left out
    * ([[Storing.skipped]]): it does not count as stored, so a sent event of its ID takes its place, and a store that
    * rewrites the whole history drops it. The store reports both ([[Storing.report]]). An unreadable event of `sent`
    * fails the rule ([[requireReadable]]). Events are immutable: where an
    * ID of `sent` names other stored content, the result fails, and the store keeps its record, reports it and confirms
    * none of the sent events. A store that keeps one record per event may give only the stored events that `sent`
    * names where they are stored under its format; any failure to read `stored` counts as unreadable.
    */
  def storing(sent: InteractionHistoryJson)(stored: => Option[InteractionHistoryJson]): Try[Storing] = {
    sent.requireReadable()
    Try(stored.map { record =>
      require(record.format == sent.format, s"The stored history has the format ${record.format.name}, the sent one ${sent.format.name}")
      record.toTyped
      record
    }) match {
      case Failure(unreadable) => Success(Storing(sent, Set.empty, Some(unreadable), Nil))
      case Success(None) => Success(Storing(sent, Set.empty, None, Nil))
      case Success(Some(base)) => Try(Storing(fromHistory(sent.format, base.typedAs(sent.format).mergeWith(sent.typedAs(sent.format)),
        base.writtenEvents ++ sent.writtenEvents, Nil), base.eventIds, None, base.unreadableEvents))
    }
  }

  private def reportUnreadable(key: String, errors: Seq[Throwable], warn: (String, Throwable) => Unit): Unit =
    errors.foreach(warn(s"Left out an unreadable event of the history of $key", _))

  def fromHistory[F <: InteractionFormat](format: F, history: InteractionHistory[F]): InteractionHistoryJson =
    fromHistory(format, history, Map.empty, Nil)

  /** `history` written by the current codecs, keeping the events (by ID) that `written` holds as they wrote them;
    * `unreadable` are the errors of the events left out where it was read.
    */
  private def fromHistory[F <: InteractionFormat](format: F, history: InteractionHistory[F],
      written: Map[EventId, WrittenEvent], unreadable: Seq[Throwable]): InteractionHistoryJson =
    Written(format, history, InteractionFormat.codecsFor(format).historyJson(history, written.get(_).map(_.json)), written, unreadable)

  /** An event's JSON as the current codecs wrote it, and its text, rendered once for every envelope that holds it
    * ([[JsonText]]: every store joins it into the text of its record again).
    */
  private[model] final class WrittenEvent(val json: ujson.Value) {
    lazy val text: String = JsonText.render(json)
  }

  /** An envelope the current codecs wrote from `history`, which it holds instead of decoding its JSON again; its text
    * joins its events' texts, those of `reused` as they were rendered.
    */
  private final class Written[F <: InteractionFormat](writtenFormat: F, history: InteractionHistory[F], json: ujson.Value,
      reused: Map[EventId, WrittenEvent], unreadable: Seq[Throwable]) extends InteractionHistoryJson(writtenFormat, json) {
    private lazy val events: Seq[(EventId, WrittenEvent)] = InteractionFormat.codecsFor(writtenFormat).eventsOf(json)
      .map((id, event) => id -> reused.get(id).filter(_.json eq event).getOrElse(WrittenEvent(event)))
    // The format singleton determines the history's type.
    override lazy val toTyped: InteractionHistory[this.format.type] = history.asInstanceOf[InteractionHistory[this.format.type]]
    override private[model] lazy val writtenEvents: Map[EventId, WrittenEvent] = events.toMap
    override def unreadableEvents: Seq[Throwable] = unreadable
    override lazy val serialized: String = text(format, events.iterator.map(_._2.text))
  }

  /** The text [[serialized]] writes for an envelope of `format` whose events are written as `events`, in their order:
    * compact JSON writes an array as its items' texts.
    */
  private def text(format: InteractionFormat, events: Iterator[String]): String = {
    val empty = JsonText.write(InteractionHistoryJson(format, InteractionFormat.codecsFor(format).historyJson(InteractionHistory.empty(format), _ => None)))
    val values = empty.lastIndexOf("[]") + 1
    events.mkString(empty.substring(0, values), ",", empty.substring(values))
  }

  /** An envelope for a history read as text, e.g. from a database column; malformed JSON fails here. */
  def apply(format: InteractionFormat, historyJson: String): InteractionHistoryJson =
    ParsingContext(s"interaction history (${format.name})", historyJson)(InteractionHistoryJson(format, JsonText.parse(historyJson)))

  /** The history of the events saved as `texts` ([[eventTexts]]), read like a stored record: an event that cannot be
    * read is left out ([[unreadableEvents]]).
    */
  def ofEvents(format: InteractionFormat, texts: Iterable[String]): InteractionHistoryJson = ofEventJson(format, texts.map(eventJson))

  /** The JSON of an event saved as `text`; malformed text becomes a JSON string, which reads as an unreadable event. */
  private def eventJson(text: String): ujson.Value = Try(JsonText.parse(text)).getOrElse(ujson.Str(text))

  private def ofEventJson(format: InteractionFormat, events: Iterable[ujson.Value]): InteractionHistoryJson = {
    val decoded = InteractionHistoryJson(format, InteractionFormat.codecsFor(format).historyOf(events))
    decoded.toTyped
    decoded
  }

  /** The latest answer with its feedback ([[InteractionHistory.latestAnswerEvents]]) among the events saved as `texts`
    * ([[eventTexts]]). Only that answer and the feedback events are decoded: the other answers, which make a long
    * history slow to read, are found by their metadata ([[InteractionFormat.Codecs.answerMetadataOf]]) and left out.
    */
  def latestOfEvents(format: InteractionFormat, texts: Iterable[String]): InteractionHistoryJson = {
    val codecs = InteractionFormat.codecsFor(format)
    val events = texts.map(eventJson).toSeq.map(event => event -> Try(codecs.answerMetadataOf(event)))
    val answers = events.collect { case (event, Success(Some(metadata))) => event -> metadata }
    val latest = InteractionHistory.latestBy(answers)(_._2).map(_._1)
    // Events whose metadata cannot be read are decoded with the feedback, so that the read reports them.
    val decoded = ofEventJson(format, latest.toSeq ++ events.collect { case (event, Success(None) | Failure(_)) => event })
    decoded.only(decoded.toTyped.latestAnswerEvents.map(_.eventId))
  }

  def deserialize(value: String): InteractionHistoryJson = ParsingContext("interaction history envelope", value) {
    val decoded = JsonText.read[InteractionHistoryJson](value)
    decoded.toTyped // Validate at the storage boundary, including events and feedback.
    decoded
  }

  /** The storage read rule: each stored record is decoded and narrowed to the strategy's selection
    * ([[InteractionHistoryJson.selected]]). A record that cannot be read is reported and left out, so that it cannot
    * hide the others; so is each event of a readable record that cannot be read ([[unreadableEvents]]), which the
    * result no longer names, so that it is reported once.
    */
  def readable[K, S](stored: Iterable[(K, S)])(decode: S => InteractionHistoryJson, strategy: EventSyncStrategy,
      discarded: (K, Throwable) => Unit): Map[K, InteractionHistoryJson] =
    stored.flatMap { (key, value) =>
      Try(decode(value).selected(strategy)).fold(
        error => {
          discarded(key, error);
          None
        }, history => {
          history.unreadableEvents.foreach(discarded(key, _))
          Some(key -> (if history.unreadableEvents.isEmpty then history
            else fromHistory[history.format.type](history.format, history.toTyped, history.writtenEvents, Nil)))
        })
    }.toMap
}
