package it.evadid.workbook.interactions.predictRun

import it.evadid.core.util.error.SerializedException
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionFormat.PredictRunInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable

/** Running a given `program` after predicting what it does: its `result` stays covered until the learner has answered
  * the interaction `prediction` of the same workbook and runs the program; then result and prediction stand together,
  * and the prediction's line can no longer be used. Any answer other than the start is a prediction, right or wrong.
  * The answer is whether it was run; running is final, so it has no earlier answers to return to.
  *
  * The prediction is an exercise of its own, of any kind, which this one names by its ID
  * ([[it.evadid.workbook.elements.structure.ContentReferences]] checks it).
  */
final case class PredictRunInteraction(override val elementId: ElementId, program: ProgrammingState, result: DerivedContent,
    prediction: ElementId) extends WorkbookInteractionElement[PredictRunInteractionFormat.type] {

  override val associatedFactory = PredictRunInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Nil
  override val defaultValue: Boolean = false
  override val offersEarlierAnswers: Boolean = false

  override def shownContents: Seq[WorkbookContent] = Seq(result)
}

object PredictRunInteraction {
  /** Runs `program` to see what it draws. */
  def drawing(elementId: ElementId, program: ProgrammingState, prediction: ElementId): PredictRunInteraction =
    PredictRunInteraction(elementId, program, DerivedContent(WorkbookContent(InteractionEditorLabel.PredictRun("Result")),
      ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.Fixed(program)))), prediction)

  val factory: SimpleWorkbookElementFactory[PredictRunInteraction] = new SimpleWorkbookElementFactory[PredictRunInteraction] {
    override protected val constructorFieldOrder = List("elementId", "program", "result", "prediction")

    override def finishSerialization(base: WorkbookElementSerializable, e: PredictRunInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("program", e.program)
        .withElementAddedAs("result", e.result)
        .withElementAddedAs("prediction", e.prediction)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, PredictRunInteraction] =
      for {
        program <- e.getElementAs[ProgrammingState]("program")
        result <- e.getElementAs[DerivedContent]("result")
        prediction <- e.getElementAs[ElementId]("prediction")
      } yield PredictRunInteraction(e.elementId, program, result, prediction)
  }
}
