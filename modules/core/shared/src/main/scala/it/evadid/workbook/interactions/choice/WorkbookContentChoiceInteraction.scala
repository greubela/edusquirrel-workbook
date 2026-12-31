package it.evadid.workbook.interactions.choice

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.{ElementId, FeedbackRunningBehavior}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.InteractionFormat.ChoiceInteractionFormat
import it.evadid.workbook.abstractions.WorkbookInteractionElement
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.*
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import java.time.Instant
import upickle.default.*

/** `explanations` optionally say, by option index, why an option is right or wrong ([[ChoiceGrader]]); `hintCards` are the
  * author's hints, shown one after another ([[HintCardScaffolder]]).
  */
case class WorkbookContentChoiceInteraction(elementId: ElementId, config: ChoiceConfig, options: Seq[ChoiceOptionWorkbookContent],
    explanations: Map[Int, LanguageMapContentId] = Map.empty, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[ChoiceInteractionFormat.type] {
  require(options.nonEmpty && options.map(_.content).distinct.size == options.size, "Provide distinct nonempty choices")
  require(options.forall(_.gradingForChoice.isDefined) || options.forall(_.gradingForChoice.isEmpty), "Either all or none of the options must have gradings")
  require(explanations.keySet.forall(options.indices.contains) && (explanations.isEmpty || options.forall(_.gradingForChoice.isDefined)),
    "Explanations belong to options of a graded choice")
  override lazy val childrenOfThisElement = Nil
  override val defaultValue = ChoiceState(Seq.empty)
  override val associatedFactory = WorkbookContentChoiceInteraction.factory

  override def shownContents: Seq[WorkbookContent] = options.map(_.content)

  override val gradingElements = Option.when(options.forall(_.gradingForChoice.nonEmpty))(
    ChoiceGrader(options, config.multiple, config.gradingBehavior, explanations)).toSeq

  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(
    HintCardScaffolder[ChoiceState, Unit, Unit](hintCards)).toSeq

  override def validateState(state: ChoiceState): Unit = {
    require(state.selectionEvents.forall(event => options.contains(event.selected)), "Stored choice does not belong to this exercise")
    require(config.multiple || state.selectedOptions.size <= 1, "Only one choice may be selected")
  }

  /** Indices of the selected options that are graded incorrect. */
  override def wrongParts(state: ChoiceState): Set[Int] = ChoiceGrader.wrongSelections(options, state)

  def select(state: ChoiceState, index: Int, selected: Boolean, timestamp: Instant = Instant.now()): ChoiceState = {
    validateState(state)
    require(options.indices.contains(index), "Choice index is outside the exercise")
    val option = options(index)
    if state.selectedOptions.contains(option) == selected then state
    else {
      val removed = if selected && !config.multiple then state.selectedOptions else Seq.empty
      state.copy(selectionEvents = state.selectionEvents ++ removed.map(ChoiceSelectedEvent(timestamp, _, false)) :+
        ChoiceSelectedEvent(timestamp, option, selected))
    }
  }
}

object WorkbookContentChoiceInteraction {

  /** A choice among the texts `options`, graded when the learner checks it, not on every selection, where `expected`
    * names the right options by index; `explanations` (by option index) say why an option is right or wrong.
    */
  def of(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      allowMultiple: Boolean = false, expected: Option[Seq[Int]] = None,
      explanations: Map[Int, LanguageMapContentId] = Map.empty, hintCards: Seq[LanguageMapContentId] = Nil): WorkbookContentChoiceInteraction = {
    require(expected.forall(indices => indices.distinct == indices && indices.forall(options.indices.contains) && (allowMultiple || indices.size <= 1)),
      "Expected choices must belong to the exercise")
    WorkbookContentChoiceInteraction(elementId, ChoiceConfig(instruction, Some(allowMultiple), FeedbackRunningBehavior.RUN_ONLY_MANUALLY),
      options.zipWithIndex.map { (id, index) =>
        ChoiceOptionWorkbookContent(WorkbookContent(id), expected.map(indices => GradingForChoice.whether(indices.contains(index))))
      }, explanations, hintCards)
  }

  /** [[of]] with the right options named instead of counted; a name that is not an option fails when the workbook is
    * built.
    */
  def ticked(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      expected: Seq[LanguageMapContentId], allowMultiple: Boolean = false): WorkbookContentChoiceInteraction = {
    require(expected.forall(options.contains), s"Expected choices of $elementId must be among its options")
    of(elementId, instruction, options, allowMultiple, Option.when(expected.nonEmpty)(expected.map(options.indexOf)))
  }
  case class ChoiceConfig(instruction: LanguageMapContentId, allowMultipleSelected: Option[Boolean], gradingBehavior: FeedbackRunningBehavior) derives ReadWriter {
    /** Whether several options may be selected; a choice without the setting is a single choice. */
    def multiple: Boolean = allowMultipleSelected.contains(true)
  }

  case class GradingForChoice(answerCorrectness: Verdict, feedbackIfChosen: LanguageMapContentId) derives ReadWriter

  object GradingForChoice {
    /** An option graded only by whether it is right: its feedback is "correct" or the general request to try again
      * ([[ChoiceGrader.tryAgain]]). */
    def whether(correct: Boolean): GradingForChoice =
      if correct then GradingForChoice(Verdict.Correct, ChoiceGrader.correct) else GradingForChoice(Verdict.Incorrect, ChoiceGrader.tryAgain)
  }

  case class ChoiceOptionWorkbookContent(content: WorkbookContent, gradingForChoice: Option[GradingForChoice]) derives ReadWriter {
    /** Whether the option is graded right. */
    def isCorrect: Boolean = gradingForChoice.exists(_.answerCorrectness.isCorrect)
  }

  case class ChoiceSelectedEvent(timestamp: Instant, selected: ChoiceOptionWorkbookContent, isSelected: Boolean = true) derives ReadWriter

  case class ChoiceState(selectionEvents: Seq[ChoiceSelectedEvent]) derives ReadWriter {
    private lazy val ordered = selectionEvents.zipWithIndex.sortBy((event, index) => (event.timestamp, index)).map(_._1)
    lazy val selectedOptions: Seq[ChoiceOptionWorkbookContent] = ordered.foldLeft(Vector.empty[ChoiceOptionWorkbookContent]) { (selected, event) =>
      val remaining = selected.filterNot(_ == event.selected)
      if event.isSelected then remaining :+ event.selected else remaining
    }
    lazy val isAnswered: Boolean = selectedOptions.nonEmpty
  }

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[WorkbookContentChoiceInteraction] {
    override protected val constructorFieldOrder = List("elementId", "config", "options", "explanations", "hintCards")

    // A choice without explanations or hint cards is written as before they existed.
    override def finishSerialization(base: WorkbookElementSerializable, e: WorkbookContentChoiceInteraction): WorkbookElementSerializable = {
      val written = base.withElementAddedAs("config", e.config).withElementAddedAs("options", e.options)
      val explained = if e.explanations.isEmpty then written else written.withElementAddedAs("explanations", e.explanations.toSeq.sortBy(_._1))
      if e.hintCards.isEmpty then explained else explained.withElementAddedAs("hintCards", e.hintCards)
    }

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, WorkbookContentChoiceInteraction] =
      for {
        config <- e.getElementAs[ChoiceConfig]("config")
        options <- e.getElementAs[Seq[ChoiceOptionWorkbookContent]]("options")
        explanations <- e.getOptionalElementAs[Seq[(Int, LanguageMapContentId)]]("explanations", Nil)
        hintCards <- e.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield WorkbookContentChoiceInteraction(e.elementId, config, options, explanations.toMap, hintCards)
  }
}
