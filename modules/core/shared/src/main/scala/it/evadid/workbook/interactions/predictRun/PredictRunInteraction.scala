package it.evadid.workbook.interactions.predictRun

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.InteractionFormat.PredictRunInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.interactions.basic.{NumberInteraction, TextInteraction}
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.ChoiceOption
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

/** Predicting what a given `program` does and then running it: its `result` stays covered until the learner has answered
  * `prediction` and runs the program. Any answer other than the start is a prediction, right or wrong.
  *
  * The prediction is an interaction of its own inside this one ([[PredictRunInteraction.Prediction]]): it keeps its
  * answer, format and editor, so every kind of question exists once. This interaction's own answer is whether the program
  * ran; whether there is a prediction is asked of the prediction's answer. Running is final: the prediction can no longer
  * be used, and there are no earlier answers to return to.
  */
final case class PredictRunInteraction(override val elementId: ElementId, program: ProgramSource.Fixed, result: DerivedContent,
    prediction: PredictRunInteraction.Prediction) extends WorkbookInteractionElement[PredictRunInteractionFormat.type] {
  require(PredictRunInteraction.asPrediction(prediction).nonEmpty, s"The prediction of $elementId is graded, which would tell the result before the run")

  override val associatedFactory = PredictRunInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = Seq(prediction)
  override val defaultValue: Boolean = false
  override val offersEarlierAnswers: Boolean = false

  override def shownContents: Seq[WorkbookContent] = Seq(result)
}

object PredictRunInteraction {
  /** The kinds of question a prediction can be. */
  type Prediction = TextInteraction | NumberInteraction | WorkbookContentChoiceInteraction | ImageMarksInteraction

  /** `element` as a prediction: one of its kinds, and ungraded. */
  def asPrediction(element: WorkbookElement): Option[Prediction] = element match {
    case question: (TextInteraction | NumberInteraction | WorkbookContentChoiceInteraction | ImageMarksInteraction) =>
      Option.when(question.gradingElements.isEmpty)(question)
    case _ => None
  }

  /** What [[withDrawingChoice]] names the drawings. */
  private val drawingNames: Seq[LanguageMapContentId] =
    Seq(InteractionEditorLabel.PredictRun("DrawingA"), InteractionEditorLabel.PredictRun("DrawingB"), InteractionEditorLabel.PredictRun("DrawingC"))

  /** The learner answers `prediction`, a question of any kind about what `program` prints, then runs it; the result is its
    * output.
    */
  def withOutput(elementId: ElementId, program: ProgramSource.Fixed, prediction: Prediction): PredictRunInteraction =
    PredictRunInteraction(elementId, program, DerivedContent(WorkbookContent(InteractionEditorLabel.PredictRun("Result")), ContentView.Output(program)), prediction)

  /** The learner predicts in their own words what `program` draws, then runs it. The words are saved as the answer
    * `predictionId`; `hintCards` help with them ([[TextInteraction]]).
    */
  def withTextPrediction(elementId: ElementId, program: ProgrammingState, predictionId: ElementId,
      hintCards: Seq[LanguageMapContentId] = Nil): PredictRunInteraction =
    PredictRunInteraction(elementId, ProgramSource.Fixed(program), drawing(InteractionEditorLabel.PredictRun("Result"), program), TextInteraction(predictionId, hintCards = hintCards))

  /** The learner picks what `program` draws among what each of `programs` draws, `program` among them, then runs it. The
    * choice is saved as the answer `predictionId`; `hintCards` help with it.
    */
  def withDrawingChoice(elementId: ElementId, program: ProgrammingState, predictionId: ElementId, programs: Seq[ProgrammingState],
      hintCards: Seq[LanguageMapContentId] = Nil): PredictRunInteraction = {
    require(programs.contains(program) && programs.size <= drawingNames.size, s"$elementId offers its own drawing among at most ${drawingNames.size}")
    PredictRunInteraction(elementId, ProgramSource.Fixed(program), drawing(InteractionEditorLabel.PredictRun("Result"), program),
      WorkbookContentChoiceInteraction(predictionId, InteractionEditorLabel.PredictRun("WhichDrawing"),
        drawingNames.zip(programs).map((name, offered) => ChoiceOption(drawing(name, offered))), hintCards = hintCards))
  }

  /** What `program` draws, labelled `name`. */
  private def drawing(name: LanguageMapContentId, program: ProgrammingState): DerivedContent =
    DerivedContent(WorkbookContent(name), ContentView.Drawing(DrawingSource.DrawnBy(ProgramSource.Fixed(program))))

  val factory: WorkbookElementFactory[PredictRunInteraction] = new WorkbookElementFactory[PredictRunInteraction] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "program", "result", "prediction")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementAs[WorkbookElementReference]("prediction").map(reference => Set(reference.referencedId))

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, PredictRunInteraction] =
      for {
        source <- element.getElementAs[ProgramSource]("program")
        program <- source match {
          case fixed: ProgramSource.Fixed => Right(fixed)
          case _ => Left(SerializedException(s"${element.elementId} runs a program of its own"))
        }
        result <- element.getElementAs[DerivedContent]("result")
        reference <- element.getElementAs[WorkbookElementReference]("prediction")
        prediction <- parsedElements.get(reference.referencedId).flatMap(asPrediction)
          .toRight(SerializedException(s"${reference.referencedId} cannot be the prediction of ${element.elementId}"))
      } yield PredictRunInteraction(element.elementId, program, result, prediction)

    override def toSerializableElement(element: PredictRunInteraction): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementAddedAs[ProgramSource]("program", element.program)
        .withElementAddedAs("result", element.result)
        .withElementAddedAs[WorkbookElementReference]("prediction", element.prediction.asRef)
  }
}
