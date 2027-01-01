package it.evadid.workbook.elements.structure

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.abstractions.WorkbookStructuringType.EXERCISE_SELECTION
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.{ContentView, WorkbookContent}
import it.evadid.workbook.elements.DrawingSource.TargetOf
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.reports.InteractionProgress
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

/** A task offering its exercises to choose from: solved once at least `required` of them are
  * ([[InteractionProgress.ofSelection]]); with `required` 0 an optional deepening that never counts as open. It has no
  * answer of its own; each exercise keeps its own. See [the design](docs/architecture/exercise-selection.md).
  *
  * The exercises are programming exercises that open in Eva (not read-only), each shown as a card under its own title.
  */
final case class ExerciseSelection(override val elementId: ElementId, title: LanguageMapContentId, required: Int,
    choices: Seq[ExerciseSelection.Choice]) extends WorkbookStructureElement[ProgrammingExercise] {
  require(choices.nonEmpty, s"Exercise selection $elementId offers no exercises.")
  require(required >= 0 && required <= choices.size,
    s"Exercise selection $elementId requires $required of ${choices.size} exercises.")
  choices.foreach(choice => require(!choice.exercise.editorConfig.readOnly,
    s"Exercise selection $elementId offers the read-only exercise ${choice.exercise.elementId}, which opens in no editor."))

  override val associatedFactory = ExerciseSelection.factory

  override lazy val structureType: WorkbookStructuringType = EXERCISE_SELECTION

  override def groupElements: Seq[ProgrammingExercise] = choices.map(_.exercise)

  /** Whether the selection is an optional deepening: nothing of it is required. */
  def optional: Boolean = required == 0

  /** Whether the learner still has to solve exercises of it, given its exercises' progress in order: never for an
    * optional selection, else while fewer than `required` are correct. The rail's next open task skips the exercises of
    * a selection that needs no more.
    */
  def needsMore(progresses: Seq[InteractionProgress]): Boolean = progresses.count(_.correct) < required
}

object ExerciseSelection {
  /** One exercise of a selection with the title its card shows, which may take values ("Star polygon 15"). */
  final case class Choice(title: MessageText, exercise: ProgrammingExercise) {
    /** What the card shows of the exercise: its first target shape where it has one, else its first overview preview. */
    def preview: Option[DerivedContent] =
      exercise.shapeGraders.headOption.map(grader => DerivedContent(WorkbookContent(InteractionEditorLabel.TurtleStitch("Expected")),
        ContentView.Drawing(TargetOf(exercise.elementId, grader.testId)))).orElse(exercise.overviewPreviews.headOption)
  }

  val factory: WorkbookElementFactory[ExerciseSelection] = new WorkbookElementFactory[ExerciseSelection] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "title", "required", "titles", "exercises")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementsAs[WorkbookElementReference]("exercises").map(_.map(_.referencedId).toSet)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ExerciseSelection] =
      for {
        titles <- element.getElementsAs[MessageText]("titles")
        exercises <- element.getAndResolveWorkbookElements[ProgrammingExercise]("exercises", parsedElements)
        _ <- Either.cond(titles.size == exercises.size, (),
          SerializedException(s"Exercise selection ${element.elementId} has ${titles.size} titles for ${exercises.size} exercises."))
        title <- element.getElementAs[LanguageMapContentId]("title")
        required <- element.getElementAs[Int]("required")
      } yield ExerciseSelection(element.elementId, title, required, titles.zip(exercises).map(Choice.apply))

    override def toSerializableElement(element: ExerciseSelection): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementAddedAs("title", element.title)
        .withElementAddedAs("required", element.required)
        .withElementsAddedAs("titles", element.choices.map(_.title))
        .withElementsAddedAs[WorkbookElementReference]("exercises", element.choices.map(_.exercise.asRef))
  }
}
