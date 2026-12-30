package it.evadid.workbook.interactions.flowChain

import it.evadid.core.util.error.SerializedException
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionFormat.FlowChainInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.ReadWriter
import upickle.implicits.key

/** A part of a chain as the task gives it: a box with the task's content, or a gap the learner fills with stations. */
enum FlowChainPart derives ReadWriter {
  @key("Fixed") case Fixed(content: WorkbookContent)
  @key("Gap") case Gap
}

/** The stations a learner entered into one gap, in the chain's direction; a gap may hold none. */
case class FlowGap(stations: Seq[String]) derives ReadWriter

/** A learner's chain: the stations of each gap of the task, in the task's order. The fixed boxes are the task's, so
  * the answer holds only what the learner wrote.
  */
case class FlowChainAnswer(gaps: Seq[FlowGap]) derives ReadWriter

/** A station's place: its gap and its index there. As an insertion point the index may also be the gap's size (its
  * end).
  */
case class StationPosition(gap: Int, index: Int)

/** Why a chain cannot be edited as asked. */
enum FlowChainEditProblem {
  /** The position lies in no gap, or names no station (an insertion point: no place) of its gap. */
  case OutsidePosition
  /** The answer does not have one gap per gap of the task. */
  case DimensionMismatch
}

/** A flowchart that is a chain: boxes connected by arrows in one direction. The task's `parts` are fixed boxes and gaps
  * in any order; the learner fills each gap with any number of stations, one line of text each, and may add, remove,
  * rename and move them, also into another gap. Whether a chain is right is up to graders; without, it is ungraded.
  * Two gaps never touch: they would look like one. `hintCards` are the author's hints, shown one after another
  * ([[HintCardScaffolder]]).
  */
case class FlowChainInteraction(override val elementId: ElementId, parts: Seq[FlowChainPart],
    hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[FlowChainInteractionFormat.type] {

  require(parts.contains(FlowChainPart.Gap), "A chain needs a gap")
  require(parts.sliding(2).forall(pair => pair.size < 2 || pair.exists(_ != FlowChainPart.Gap)), "Two gaps must not touch")

  /** The number of gaps, which every answer has. */
  val gapCount: Int = parts.count(_ == FlowChainPart.Gap)

  /** The number of gaps before the part at `partIndex`: for a gap, its own number. */
  def gapsBefore(partIndex: Int): Int = parts.take(partIndex).count(_ == FlowChainPart.Gap)

  override val associatedFactory = FlowChainInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(HintCardScaffolder[FlowChainAnswer, Unit, Unit](hintCards)).toSeq

  override def shownContents: Seq[WorkbookContent] = parts.collect { case FlowChainPart.Fixed(content) => content }

  /** Every gap holds one empty station, the box the learner starts with. */
  override val defaultValue: FlowChainAnswer = FlowChainAnswer(Seq.fill(gapCount)(FlowGap(Seq(""))))

  override def validateState(answer: FlowChainAnswer): Unit =
    require(answer.gaps.size == gapCount, "Stored chain does not have the exercise's gaps")

  /** `answer` with an empty station at the insertion point `at`. */
  def insert(answer: FlowChainAnswer, at: StationPosition): Either[FlowChainEditProblem, FlowChainAnswer] =
    inserted(answer, at, "")

  /** `answer` with an empty station at the end of `gap`. */
  def append(answer: FlowChainAnswer, gap: Int): Either[FlowChainEditProblem, FlowChainAnswer] =
    stationsOf(answer, gap).flatMap(stations => insert(answer, StationPosition(gap, stations.size)))

  /** `answer` without the station at `at`. */
  def remove(answer: FlowChainAnswer, at: StationPosition): Either[FlowChainEditProblem, FlowChainAnswer] =
    station(answer, at).map(_ => withGap(answer, at.gap, _.patch(at.index, Nil, 1)))

  /** `answer` with `text` as the station at `at`, kept as written. */
  def rename(answer: FlowChainAnswer, at: StationPosition, text: String): Either[FlowChainEditProblem, FlowChainAnswer] =
    station(answer, at).map(_ => withGap(answer, at.gap, _.updated(at.index, text)))

  /** `answer` with the station at `from` moved to the insertion point `to`, counted without the moved station (where
    * it lands among the others).
    */
  def move(answer: FlowChainAnswer, from: StationPosition, to: StationPosition): Either[FlowChainEditProblem, FlowChainAnswer] =
    for {
      text <- station(answer, from)
      rest <- remove(answer, from)
      moved <- inserted(rest, to, text)
    } yield moved

  /** The place, counted with the moved station, before which a move from `from` to `to` lands. */
  def landsBefore(from: StationPosition, to: StationPosition): StationPosition =
    if to.gap == from.gap && to.index >= from.index then to.copy(index = to.index + 1) else to

  private def inserted(answer: FlowChainAnswer, at: StationPosition, text: String): Either[FlowChainEditProblem, FlowChainAnswer] =
    for {
      stations <- stationsOf(answer, at.gap)
      _ <- Either.cond(at.index >= 0 && at.index <= stations.size, (), FlowChainEditProblem.OutsidePosition)
    } yield withGap(answer, at.gap, _.patch(at.index, Seq(text), 0))

  private def station(answer: FlowChainAnswer, at: StationPosition): Either[FlowChainEditProblem, String] =
    stationsOf(answer, at.gap).flatMap(_.lift(at.index).toRight(FlowChainEditProblem.OutsidePosition))

  private def stationsOf(answer: FlowChainAnswer, index: Int): Either[FlowChainEditProblem, Seq[String]] =
    for {
      _ <- Either.cond(answer.gaps.size == gapCount, (), FlowChainEditProblem.DimensionMismatch)
      found <- answer.gaps.lift(index).toRight(FlowChainEditProblem.OutsidePosition)
    } yield found.stations

  private def withGap(answer: FlowChainAnswer, index: Int, change: Seq[String] => Seq[String]): FlowChainAnswer =
    FlowChainAnswer(answer.gaps.updated(index, FlowGap(change(answer.gaps(index).stations))))
}

object FlowChainInteraction {

  val factory: SimpleWorkbookElementFactory[FlowChainInteraction] = new SimpleWorkbookElementFactory[FlowChainInteraction] {
    override protected val constructorFieldOrder = List("elementId", "parts", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, e: FlowChainInteraction): WorkbookElementSerializable = {
      val withParts = base.withElementAddedAs("parts", e.parts)
      if e.hintCards.isEmpty then withParts else withParts.withElementAddedAs("hintCards", e.hintCards)
    }

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, FlowChainInteraction] =
      for {
        parts <- e.getElementAs[Seq[FlowChainPart]]("parts")
        hintCards <- e.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield FlowChainInteraction(e.elementId, parts, hintCards)
  }
}
