package it.evadid.workbook.abstractions.feedback

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.StateReference
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import upickle.default.*
import upickle.implicits.key

import java.time.Instant

/** How generating one feedback ended. A result of the answer, also a negative one (a failed test, a program that
  * raised an error), is `Completed`; `Failed` and `Stopped` mean that the producer gave none, so a forced request
  * generates it again ([[shouldRetry]]). `partial` holds what arrived before, of a producer that sends parts.
  */
enum FeedbackOutcome[+V] {
  case Completed(value: V)
  case Failed(failure: FeedbackFailure, partial: Option[V])
  /** Stopped on request, or because its answer changed. */
  case Stopped(partial: Option[V])

  def completed: Boolean = this match {
    case Completed(_) => true
    case _ => false
  }

  /** Whether a forced request generates the feedback again: a completed one is the answer's result and is kept. */
  def shouldRetry: Boolean = !completed

  /** The same outcome with its value or parts transformed by `f`. */
  def map[W](f: V => W): FeedbackOutcome[W] = this match {
    case Completed(value) => Completed(f(value))
    case Failed(failure, partial) => Failed(failure, partial.map(f))
    case Stopped(partial) => Stopped(partial.map(f))
  }

  /** The result, or what arrived before the producer failed or stopped. */
  def arrived: Option[V] = this match {
    case Completed(value) => Some(value)
    case Failed(_, partial) => partial
    case Stopped(partial) => partial
  }
}

object FeedbackOutcome {
  given [V](using ReadWriter[V]): ReadWriter[FeedbackOutcome[V]] = readwriter[ujson.Value].bimap[FeedbackOutcome[V]]({
    case Completed(value) => ujson.Obj("$type" -> "Completed", "value" -> writeJs(value))
    case Failed(failure, partial) => ujson.Obj("$type" -> "Failed", "failure" -> writeJs(failure), "partial" -> writeJs(partial))
    case Stopped(partial) => ujson.Obj("$type" -> "Stopped", "partial" -> writeJs(partial))
  }, json => json("$type").str match {
    case "Completed" => Completed(JsonText.read[V](json("value")))
    case "Failed" => Failed(JsonText.read[FeedbackFailure](json("failure")), JsonText.read[Option[V]](json("partial")))
    case "Stopped" => Stopped(JsonText.read[Option[V]](json("partial")))
    case other => throw IllegalArgumentException(s"Unknown feedback outcome $other")
  })
}

/** What is known about one feedback of one answer in a session. */
enum FeedbackState[+V] {
  case NotRequested
  /** Recorded as requested without a result here: it runs in another session, or its session ended first. */
  case Requested(since: Instant)
  /** Running in this session; `partial` holds the parts that arrived so far, of a producer that sends parts. */
  case Running(partial: Option[V], since: Instant)
  case Ended(outcome: FeedbackOutcome[V], at: Instant)

}

/** Who produces a feedback of an answer; it determines the feedback's value type `V`, so records of equal sources hold
  * values of the same type ([[FeedbackRecord.as]]).
  */
sealed trait FeedbackSource[V] {
  def valueCodec: ReadWriter[V]

  /** Whether two values of this source answer the same request, so that a completed one supersedes the other: by
    * default every value answers the one request there is.
    */
  def sameRequest(first: V, second: V): Boolean = true
}

object FeedbackSource {
  /** The annotations of `format` ([[AnnotationFormat]]); of a format whose requests run side by side, its records tell
    * which request each answers ([[AnnotationFormat.answers]]).
    */
  @key("annotation")
  final case class Annotation[A](format: AnnotationFormat[?, A]) extends FeedbackSource[A] {
    def valueCodec: ReadWriter[A] = format.codec

    override def sameRequest(first: A, second: A): Boolean = format.sameRequest(first, second)
  }

  given ReadWriter[FeedbackSource[?]] = readwriter[ujson.Value].bimap[FeedbackSource[?]]({
    case Annotation(format) => ujson.Obj("$type" -> "annotation", "format" -> format.persistedName)
  }, json => json("$type").str match {
    case "annotation" => Annotation(AnnotationFormat.registry.read(json("format").str))
    case other => throw IllegalArgumentException(s"Unknown feedback source $other")
  })
}

/** One recorded feedback: who produced it, for which answer (by reference), how it ended and when. */
final case class FeedbackRecord[V](source: FeedbackSource[V], state: StateReference, outcome: FeedbackOutcome[V], time: Instant) {
  /** This record as one of `other`, a source equal to its own: equal sources hold values of the same type. */
  def as[W](other: FeedbackSource[W]): Option[FeedbackRecord[W]] =
    Option.when(source == other)(this.asInstanceOf[FeedbackRecord[W]])
}

object FeedbackRecord {
  /** The record that stands for an answer and source among `records`: a completed one beats a failed or stopped one,
    * otherwise the later one wins.
    */
  def preferred[V](records: Iterable[FeedbackRecord[V]]): Option[FeedbackRecord[V]] =
    records.maxByOption(record => (record.outcome.completed, record.time))

  /** The value is saved with its source's codec; the source selects that codec when reading. */
  given ReadWriter[FeedbackRecord[?]] = readwriter[ujson.Value].bimap[FeedbackRecord[?]](record => encode(record), decode)

  private def encode[V](record: FeedbackRecord[V]): ujson.Value = {
    given ReadWriter[V] = record.source.valueCodec

    ujson.Obj("source" -> writeJs[FeedbackSource[?]](record.source), "state" -> writeJs(record.state),
      "outcome" -> writeJs(record.outcome), "time" -> writeJs(record.time))
  }

  private def decode(json: ujson.Value): FeedbackRecord[?] = typed(JsonText.read[FeedbackSource[?]](json("source")), json)

  private def typed[V](source: FeedbackSource[V], json: ujson.Value): FeedbackRecord[V] = {
    given ReadWriter[V] = source.valueCodec

    FeedbackRecord(source, JsonText.read[StateReference](json("state")), JsonText.read[FeedbackOutcome[V]](json("outcome")),
      JsonText.read[Instant](json("time")))
  }
}
