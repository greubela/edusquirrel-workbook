package it.evadid.workbook.interactions.predictRun

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionFormat.PredictRunInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

/** Predicting what a given `program` does and then running it: its `result` stays covered until the learner has answered
  * `prediction` and runs the program. Any answer other than the start is a prediction, right or wrong.
  *
  * The prediction is an interaction of its own inside this one: it keeps its answer, format and editor, so every kind
  * of question exists once. This interaction's answer is its [[PredictRunProgress]]. Running is final: the
  * prediction can no longer be used, and there are no earlier answers to return to.
  */
final case class PredictRunInteraction(override val elementId: ElementId, program: ProgrammingState, result: DerivedContent,
    prediction: WorkbookInteractionElement[? <: InteractionFormat]) extends WorkbookInteractionElement[PredictRunInteractionFormat.type] {

  override val associatedFactory = PredictRunInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Seq(prediction)
  override val defaultValue: PredictRunProgress = PredictRunProgress.Open
  override val offersEarlierAnswers: Boolean = false

  override def shownContents: Seq[WorkbookContent] = Seq(result)
}

object PredictRunInteraction {
  /** The learner predicts in their own words what `program` draws, then runs it. The words are saved as the answer
    * `predictionId`; `hintCards` help with them ([[TextInteraction]]).
    */
  def withTextPrediction(elementId: ElementId, program: ProgrammingState, predictionId: ElementId,
      hintCards: Seq[LanguageMapContentId] = Nil): PredictRunInteraction =
    PredictRunInteraction(elementId, program, drawing(program), TextInteraction(predictionId, hintCards = hintCards))

  private def drawing(program: ProgrammingState): DerivedContent =
    DerivedContent(WorkbookContent(InteractionEditorLabel.PredictRun("Result")), ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.Fixed(program))))

  val factory: WorkbookElementFactory[PredictRunInteraction] = new WorkbookElementFactory[PredictRunInteraction] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "program", "result", "prediction")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementAs[WorkbookElementReference]("prediction").map(reference => Set(reference.referencedId))

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, PredictRunInteraction] =
      for {
        program <- element.getElementAs[ProgrammingState]("program")
        result <- element.getElementAs[DerivedContent]("result")
        reference <- element.getElementAs[WorkbookElementReference]("prediction")
        prediction <- parsedElements.get(reference.referencedId).collect { case found: WorkbookInteractionElement[?] => found }
          .toRight(SerializedException(s"${element.elementId} has no interaction ${reference.referencedId} as its prediction"))
      } yield PredictRunInteraction(element.elementId, program, result, prediction)

    override def toSerializableElement(element: PredictRunInteraction): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementAddedAs("program", element.program)
        .withElementAddedAs("result", element.result)
        .withElementAddedAs[WorkbookElementReference]("prediction", element.prediction.asRef)
  }
}
