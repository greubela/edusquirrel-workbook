package it.evadid.workbook.abstractions.feedback

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.{FeedbackEntity, StateReference}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.scaffolding.Hint as HintValue
import upickle.default.*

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

  /** `preferred`, the value that stands for an answer, completed with what `other` adds: by default nothing. */
  def completedWith(preferred: V, other: V): V = preferred
}

object FeedbackSource {
  /** The annotations of `format` ([[AnnotationFormat]]); of a format whose requests run side by side, its records tell
    * which request each answers ([[AnnotationFormat.answers]]).
    */
  final case class Annotation[A](format: AnnotationFormat[?, A]) extends FeedbackSource[A] {
    def valueCodec: ReadWriter[A] = format.codec

    override def sameRequest(first: A, second: A): Boolean = format.sameRequest(first, second)
  }

  /** The hints of the interaction's scaffolder, which `entity` names; `SA` is its format's data
    * ([[it.evadid.workbook.abstractions.InteractionFormat.Scaffolding]]), whose codec the format gives when reading.
    * A newer hint takes the languages it lacks from an older one.
    */
  final case class Hint[SA](entity: FeedbackEntity)(using data: ReadWriter[SA]) extends FeedbackSource[HintValue[SA]] {
    def valueCodec: ReadWriter[HintValue[SA]] = summon

    override def completedWith(preferred: HintValue[SA], other: HintValue[SA]): HintValue[SA] = preferred.withTranslationsOf(other)
  }

  /** Sources as saved, e.g. `{"$type":"annotation","format":"ProgramTrace"}`; hints carry `hintData`, the data codec of
    * the format whose histories are read.
    */
  def codec[SA](hintData: ReadWriter[SA]): ReadWriter[FeedbackSource[?]] = readwriter[ujson.Value].bimap[FeedbackSource[?]]({
    case Annotation(format) => ujson.Obj("$type" -> "annotation", "format" -> format.name)
    case hint: Hint[?] => ujson.Obj("$type" -> "hint", "entity" -> writeJs(hint.entity))
  }, json => json("$type").str match {
    case "annotation" => Annotation(AnnotationFormat.fromName(json("format").str))
    case "hint" => Hint(JsonText.read[FeedbackEntity](json("entity")))(using hintData)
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
    * otherwise the later one wins. A completed one takes what the other completed ones add
    * ([[FeedbackSource.completedWith]], e.g. a hint's missing translations).
    */
  def preferred[V](records: Iterable[FeedbackRecord[V]]): Option[FeedbackRecord[V]] =
    records.maxByOption(record => (record.outcome.completed, record.time)).map {
      case record@FeedbackRecord(source, _, FeedbackOutcome.Completed(value), _) =>
        val others = records.toSeq.filterNot(_ eq record).sortBy(_.time).reverse.collect { case FeedbackRecord(_, _, FeedbackOutcome.Completed(other), _) => other }
        record.copy(outcome = FeedbackOutcome.Completed(others.foldLeft(value)(source.completedWith)))
      case record => record
    }

  /** Records as saved, the value with its source's codec, which selects it when reading; `sources` reads the sources
    * ([[FeedbackSource.codec]]).
    */
  def codec(sources: ReadWriter[FeedbackSource[?]]): ReadWriter[FeedbackRecord[?]] =
    readwriter[ujson.Value].bimap[FeedbackRecord[?]](record => encode(record, sources), json => typed(JsonText.read[FeedbackSource[?]](json("source"))(using sources), json))

  private def encode[V](record: FeedbackRecord[V], sources: ReadWriter[FeedbackSource[?]]): ujson.Value = {
    given ReadWriter[V] = record.source.valueCodec

    ujson.Obj("source" -> writeJs[FeedbackSource[?]](record.source)(using sources), "state" -> writeJs(record.state),
      "outcome" -> writeJs(record.outcome), "time" -> writeJs(record.time))
  }

  private def typed[V](source: FeedbackSource[V], json: ujson.Value): FeedbackRecord[V] = {
    given ReadWriter[V] = source.valueCodec

    FeedbackRecord(source, JsonText.read[StateReference](json("state")), JsonText.read[FeedbackOutcome[V]](json("outcome")),
      JsonText.read[Instant](json("time")))
  }
}

/** Which recorded feedback a reader asks for: the sources it takes, and a record of one of them typed as its value
  * (e.g. one source, or the hints of every scaffolder). History projections take one, so each kind names only this.
  */
final case class FeedbackSelection[V](matches: FeedbackSource[?] => Boolean, typed: FeedbackRecord[?] => Option[FeedbackRecord[V]])

object FeedbackSelection {
  /** The feedback of `source` alone. */
  def of[V](source: FeedbackSource[V]): FeedbackSelection[V] = FeedbackSelection(_ == source, _.as(source))
}
