package it.evadid.workbook.interactions.choice

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.ElementId
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.InteractionFormat.ChoiceInteractionFormat
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import java.time.Instant
import upickle.default.*

import scala.util.Try

/** A choice among `options`, one or, when `multiple`, several of them. Like an assignment's `expected`, `expected`
  * names the right options by index: with it a [[ChoiceGrader]] grades the choice, without it is ungraded, as a survey.
  * An option carries its feedback ([[ChoiceOption]]); `hintCards` are the author's hints, shown one after another
  * ([[HintCardScaffolder]]).
  */
case class WorkbookContentChoiceInteraction(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[ChoiceOption],
    multiple: Boolean = false, expected: Option[Seq[Int]] = None, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[ChoiceInteractionFormat.type] {
  require(options.nonEmpty && options.map(_.content).distinct.size == options.size, "Provide distinct nonempty choices")
  require(expected.forall(WorkbookContentChoiceInteraction.expectedFits(_, options.size, multiple)),
    "Expected choices are distinct options, at least one, and only one in a single choice")
  override lazy val childrenOfThisElement = Nil
  override val defaultValue = ChoiceState(Seq.empty)
  override val associatedFactory = WorkbookContentChoiceInteraction.factory

  override def shownContents: Seq[WorkbookContent] = options.map(_.content)

  override val gradingElements = expected.map(ChoiceGrader(options, multiple, _)).toSeq

  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(
    HintCardScaffolder[ChoiceState, Unit, Unit](hintCards)).toSeq

  override def validateState(state: ChoiceState): Unit = {
    require(state.selectionEvents.forall(event => options.exists(_.content == event.selected)), "Stored choice does not belong to this exercise")
    require(multiple || state.selected.size <= 1, "Only one choice may be selected")
  }

  /** Indices of the selected options that are not right. */
  override def wrongParts(state: ChoiceState): Set[Int] =
    expected.fold(Set.empty[Int])(ChoiceGrader.wrongSelections(options, _, state))

  /** Whether option `index` is selected in `state`. */
  def isSelected(state: ChoiceState, index: Int): Boolean = ChoiceGrader.selectedIndices(options, state).contains(index)

  def select(state: ChoiceState, index: Int, selected: Boolean, timestamp: Instant = Instant.now()): ChoiceState = {
    validateState(state)
    require(options.indices.contains(index), "Choice index is outside the exercise")
    val option = options(index).content
    if state.selected.contains(option) == selected then state
    else {
      val removed = if selected && !multiple then state.selected else Seq.empty
      state.copy(selectionEvents = state.selectionEvents ++ removed.map(ChoiceSelectedEvent(timestamp, _, false)) :+
        ChoiceSelectedEvent(timestamp, option, selected))
    }
  }
}

object WorkbookContentChoiceInteraction {

  /** The one rule of a choice's right options: distinct options, at least one (none is no `expected`: ungraded), and
    * only one in a single choice.
    */
  def expectedFits(expected: Seq[Int], optionCount: Int, multiple: Boolean): Boolean =
    expected.nonEmpty && expected.distinct == expected && expected.forall((0 until optionCount).contains) && (multiple || expected.size == 1)

  /** A choice among the texts `options`, graded when the learner checks it, where `expected` names the right options
    * by index; `explanations` (by option index) say why an option is right or wrong: a right option's is its
    * `explanation`, shown once the choice is right, a wrong option's its `wrongFeedback`, shown when it is chosen.
    */
  def of(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      multiple: Boolean = false, expected: Option[Seq[Int]] = None,
      explanations: Map[Int, LanguageMapContentId] = Map.empty, hintCards: Seq[LanguageMapContentId] = Nil): WorkbookContentChoiceInteraction = {
    require(explanations.keySet.forall(options.indices.contains), s"Explanations of $elementId must belong to its options")
    WorkbookContentChoiceInteraction(elementId, instruction,
      options.zipWithIndex.map { (id, index) =>
        val text = explanations.get(index)
        if expected.exists(right => !right.contains(index)) then ChoiceOption(WorkbookContent(id), wrongFeedback = text)
        else ChoiceOption(WorkbookContent(id), explanation = text)
      }, multiple, expected, hintCards)
  }

  /** [[of]] with the right options named instead of counted; a name that is not an option fails when the workbook is
    * built.
    */
  def ticked(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      expected: Seq[LanguageMapContentId], multiple: Boolean = false): WorkbookContentChoiceInteraction = {
    require(expected.forall(options.contains), s"Expected choices of $elementId must be among its options")
    of(elementId, instruction, options, multiple, Option.when(expected.nonEmpty)(expected.map(options.indexOf)))
  }

  /** One option, like an assignment's item: its text, `wrongFeedback` shown when it is chosen wrongly and
    * `explanation`, why it is right or wrong, shown once the choice is right ([[ChoiceGrader]]).
    */
  case class ChoiceOption(content: WorkbookContent, wrongFeedback: Option[LanguageMapContentId] = None,
      explanation: Option[LanguageMapContentId] = None) derives ReadWriter

  /** The learner (un)selected the option showing `selected`. */
  case class ChoiceSelectedEvent(timestamp: Instant, selected: WorkbookContent, isSelected: Boolean = true) derives ReadWriter

  /** An answer: the options' contents selected and unselected, in order. */
  case class ChoiceState(selectionEvents: Seq[ChoiceSelectedEvent]) {
    private lazy val ordered = selectionEvents.zipWithIndex.sortBy((event, index) => (event.timestamp, index)).map(_._1)
    /** The contents of the selected options, in the order they were selected. */
    lazy val selected: Seq[WorkbookContent] = ordered.foldLeft(Vector.empty[WorkbookContent]) { (selected, event) =>
      val remaining = selected.filterNot(_ == event.selected)
      if event.isSelected then remaining :+ event.selected else remaining
    }
    lazy val isAnswered: Boolean = selected.nonEmpty
  }

  object ChoiceState {
    private val current: ReadWriter[ChoiceState] = macroRW

    /** The answers the version deployed for the Monks workbook wrote are read after the current reader failed
      * ([[GdpDeployedData.choiceState]]).
      */
    given ReadWriter[ChoiceState] = readwriter[ujson.Value].bimap[ChoiceState](
      state => writeJs(state)(using current),
      json => Try(JsonText.read[ChoiceState](json)(using current))
        .fold(failure => GdpDeployedData.choiceState(json).getOrElse(throw failure), identity))
  }

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[WorkbookContentChoiceInteraction] {
    override protected val constructorFieldOrder = List("elementId", "instruction", "options", "multiple", "expected", "hintCards")

    // A choice without hint cards is written without them.
    override def finishSerialization(base: WorkbookElementSerializable, e: WorkbookContentChoiceInteraction): WorkbookElementSerializable = {
      val written = base.withElementAddedAs("instruction", e.instruction).withElementAddedAs("options", e.options)
        .withElementAddedAs("multiple", e.multiple).withElementAddedAs("expected", e.expected)
      if e.hintCards.isEmpty then written else written.withElementAddedAs("hintCards", e.hintCards)
    }

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, WorkbookContentChoiceInteraction] =
      for {
        instruction <- e.getElementAs[LanguageMapContentId]("instruction")
        options <- e.getElementAs[Seq[ChoiceOption]]("options")
        multiple <- e.getElementAs[Boolean]("multiple")
        expected <- e.getElementAs[Option[Seq[Int]]]("expected")
        hintCards <- e.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield WorkbookContentChoiceInteraction(e.elementId, instruction, options, multiple, expected, hintCards)
  }
}
