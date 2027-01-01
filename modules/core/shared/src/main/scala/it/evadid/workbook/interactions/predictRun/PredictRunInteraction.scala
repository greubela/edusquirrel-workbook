package it.evadid.workbook.interactions.predictRun

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionFormat.PredictRunInteractionFormat
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** Predicting what a given `program` does and then running it: its `result` stays covered until the learner made a
  * prediction, in the way `prediction` asks for, and runs the program. Running is final: the prediction can no longer be
  * changed ([[PredictRunAnswer]]), and there are no earlier answers to return to. `hintCards` are the author's hints for
  * the prediction, shown one after another ([[HintCardScaffolder]]).
  *
  * Authors create one by the kind of its prediction, such as [[PredictRunInteraction.withTextPrediction]].
  */
final case class PredictRunInteraction(override val elementId: ElementId, program: ProgrammingState, result: DerivedContent,
    prediction: PredictionKind, hintCards: Seq[LanguageMapContentId] = Nil) extends WorkbookInteractionElement[PredictRunInteractionFormat.type] {

  override val associatedFactory = PredictRunInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue: PredictRunAnswer = PredictRunAnswer(prediction.start)
  override val offersEarlierAnswers: Boolean = false
  override val scaffoldingElements = Option.when(hintCards.nonEmpty)(HintCardScaffolder[PredictRunAnswer, Unit, Unit](hintCards)).toSeq

  override def shownContents: Seq[WorkbookContent] = Seq(result)

  override def answerContent(answer: PredictRunAnswer): Seq[WorkbookContent] = Seq(answer.prediction.content)

  override def validateState(answer: PredictRunAnswer): Unit =
    require(prediction.accepts(answer.prediction), "Stored prediction is not of the kind the exercise asks for")
}

object PredictRunInteraction {
  /** The learner predicts in their own words what `program` draws, then runs it. */
  def withTextPrediction(elementId: ElementId, program: ProgrammingState, hintCards: Seq[LanguageMapContentId] = Nil): PredictRunInteraction =
    PredictRunInteraction(elementId, program, drawing(program), PredictionKind.Text, hintCards)

  private def drawing(program: ProgrammingState): DerivedContent =
    DerivedContent(WorkbookContent(InteractionEditorLabel.PredictRun("Result")), ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.Fixed(program))))

  val factory: SimpleWorkbookElementFactory[PredictRunInteraction] = new SimpleWorkbookElementFactory[PredictRunInteraction] {
    override protected val constructorFieldOrder = List("elementId", "program", "result", "prediction", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, e: PredictRunInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("program", e.program)
        .withElementAddedAs("result", e.result)
        .withElementAddedAs("prediction", e.prediction)
        .withElementAddedAs("hintCards", e.hintCards)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, PredictRunInteraction] =
      for {
        program <- e.getElementAs[ProgrammingState]("program")
        result <- e.getElementAs[DerivedContent]("result")
        prediction <- e.getElementAs[PredictionKind]("prediction")
        hintCards <- e.getElementAs[Seq[LanguageMapContentId]]("hintCards")
      } yield PredictRunInteraction(e.elementId, program, result, prediction, hintCards)
  }
}
