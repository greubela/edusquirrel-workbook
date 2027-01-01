package it.evadid.workbook.interactions.programming

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookStructureElement, WorkbookStructuringType}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.abstractions.WorkbookStructuringType.PROGRAMMING_EXERCISE_STAGE
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import upickle.default.*

/** A task that is a stage of a programming exercise shared with other stages: its own line with its own task text,
  * solved once the tests it checks pass. It has no answer of its own: every stage of `exercise` shows and edits the
  * exercise's one program, so a later stage continues what an earlier one started. To the learner each stage is an
  * ordinary task. See [the design](docs/architecture/programming-exercise-stages.md).
  *
  * The shared exercise holds the tests of all its stages and is not placed in the workbook itself; it carries no task
  * text of its own (the stages carry the texts) and holds the hint cards of each stage.
  *
  * @param instructionText what to do, such as the function to write
  * @param checkedTests the test IDs of the exercise's tests this stage checks, usually including an earlier stage's
  * @param details more texts of the task under headings of their own, such as how the function works and an example; the
  *   editor shows them below the instruction
  * @param hintCards the stage's hint cards, one of the exercise's rows of cards (`graders.stageHintCards`)
  */
final case class ProgrammingExerciseStage(override val elementId: ElementId, exercise: ProgrammingExercise,
    instructionText: LanguageMapContentId, checkedTests: Seq[String],
    details: Seq[ProgrammingExerciseStage.Detail] = Nil, hintCards: Seq[LanguageMapContentId] = Nil) extends WorkbookStructureElement[ProgrammingExercise] {
  require(checkedTests.nonEmpty, s"Programming exercise stage $elementId checks no tests.")
  private val testIds = exercise.graders.availableGraders.map(_.testId).toSet
  checkedTests.foreach(test => require(testIds(test),
    s"Programming exercise stage $elementId checks the test $test, which ${exercise.elementId} does not have."))
  require(!exercise.editorConfig.readOnly, s"Programming exercise stage $elementId shares the read-only exercise ${exercise.elementId}.")
  require(exercise.instructionText.isEmpty && exercise.graders.hintTask.isEmpty && exercise.graders.hintCards.isEmpty,
    s"The exercise ${exercise.elementId} shared by stage $elementId has a task text or hint cards of its own; its stages carry them.")
  require(hintCards.isEmpty || exercise.graders.stageHintCards.contains(hintCards),
    s"Programming exercise stage $elementId shows hint cards ${exercise.elementId} does not have.")

  override val associatedFactory = ProgrammingExerciseStage.factory

  override lazy val structureType: WorkbookStructuringType = PROGRAMMING_EXERCISE_STAGE

  override def groupElements: Seq[ProgrammingExercise] = Seq(exercise)

  override def shownContents: Seq[WorkbookContent] =
    (instructionText +: details.flatMap(detail => Seq(detail.title, detail.text))).map(WorkbookContent(_))

  /** What the stage checks: the tests it names and the exercise's checks that hold in every stage (permissions,
    * protected functions, usage limits), and the hints it offers: its own cards. The one place deciding a stage's
    * graders and hints.
    */
  lazy val part: GradedPart[ProgrammingExerciseFormat.type] = GradedPart(this, exercise, exercise.gradingElements.filter {
    case test if exercise.graders.availableGraders.contains(test) => checkedTests.contains(test.testId)
    case _ => true
  }, exercise.scaffoldingElements.filter {
    case cards: HintCardScaffolder[?, ?, ?] => cards.cards == hintCards
    case _ => false
  }.map(_.reference))
}

object ProgrammingExerciseStage {

  /** A text of a stage's task under the heading `title`. */
  final case class Detail(title: LanguageMapContentId, text: LanguageMapContentId) derives ReadWriter

  val factory: WorkbookElementFactory[ProgrammingExerciseStage] = new WorkbookElementFactory[ProgrammingExerciseStage] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "exercise", "instructionText", "checkedTests", "details", "hintCards")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementAs[WorkbookElementReference]("exercise").map(ref => Set(ref.referencedId))

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ProgrammingExerciseStage] =
      for {
        exercise <- element.getAndResolveWorkbookElement[ProgrammingExercise]("exercise", parsedElements)
        instruction <- element.getElementAs[LanguageMapContentId]("instructionText")
        checkedTests <- element.getElementsAs[String]("checkedTests")
        details <- element.getOptionalElementAs[Seq[Detail]]("details", Nil)
        cards <- element.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield ProgrammingExerciseStage(element.elementId, exercise, instruction, checkedTests, details, cards)

    override def toSerializableElement(element: ProgrammingExerciseStage): WorkbookElementSerializable =
      toFactoryBase(element)
        .withElementAddedAs[WorkbookElementReference]("exercise", element.exercise.asRef)
        .withElementAddedAs("instructionText", element.instructionText)
        .withElementsAddedAs("checkedTests", element.checkedTests)
        .withElementsAddedAs("details", element.details)
        .withElementsAddedAs("hintCards", element.hintCards)
  }
}
