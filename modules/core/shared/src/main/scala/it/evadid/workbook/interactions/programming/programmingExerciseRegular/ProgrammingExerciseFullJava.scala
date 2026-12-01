package it.evadid.workbook.interactions.programming.programmingExerciseRegular

import it.evadid.workbook.interactions.programming.{ProgramTraceAnnotator, ProgramTransformationsAnnotator}
import it.evadid.vm.conversion.dependencies.{ProgrammingEnvironment, ProgrammingLibrary}
import it.evadid.workbook.interactions.programming.{ProgrammingExerciseEnvironment, ProgrammingTestGrader}
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.test.BeTestSuite
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

/** The list one call changes, which the editor shows afterwards: the program's `function` called with `arguments`, its
  * first list argument shown as a list or as a sudoku of 81 cells.
  */
enum ExerciseDataView derives ReadWriter {
  @upickle.implicits.key("NumberList") case NumberList(function: String, arguments: Seq[it.evadid.vm.simulation.data.ProgramArgument])
  @upickle.implicits.key("Sudoku") case Sudoku(function: String, arguments: Seq[it.evadid.vm.simulation.data.ProgramArgument])

  def call: it.evadid.vm.simulation.ProgramEntry.Call = this match {
    case NumberList(function, arguments) => it.evadid.vm.simulation.ProgramEntry.Call(function, arguments)
    case Sudoku(function, arguments) => it.evadid.vm.simulation.ProgramEntry.Call(function, arguments)
  }
}

/**
 * A Java class program. Without `dataView` the editor previews turtle drawings; with it, the editor
 * shows the list or sudoku a call changes instead. `instructionText` appears beside the editor.
 * `startingProgram` is the learner's first answer, a state the author builds as they see fit (raw Java reads its
 * `Main` as a class; see `docs/programming-state-meta-information.md`).
 */
case class ProgrammingExerciseFullJava(
                                        override val elementId: String,
                                        testSuite: Option[BeTestSuite] = None,
                                        startingProgram: ProgrammingState = ProgrammingExerciseFullJava.defaultStartingProgram,
                                        hintTask: Option[LanguageMapContentId] = None,
                                        instructionText: Option[LanguageMapContentId] = None,
                                        dataView: Option[ExerciseDataView] = None,
                                        environment: ProgrammingEnvironment = ProgrammingEnvironment.all
                                      ) extends WorkbookInteractionElement[ProgrammingExerciseWithLlmScaffoldingAndGrading.type]
    with ProgrammingExerciseEnvironment derives upickle.default.ReadWriter {
  override val associatedFactory = ProgrammingExerciseFullJava.factory

  override val defaultValue: ProgrammingState = startingProgram
  override val gradingElements = ProgrammingTestGrader.inEnvironment(testSuite.toList.flatMap(_.graders), environment)
  override val annotationElements = List(ProgramTraceAnnotator(environment), ProgramTransformationsAnnotator(environment))
  override def withShownEditsCommitted(value: InteractionStateType) = ProgrammingState.withShownEditsCommitted(value)
  override val scaffoldingElement = hintTask.map(task =>
    new ProgrammingHintScaffolder(ProgrammingHintScaffolder.Exercise(defaultValue, gradingElements), task))

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
}

object ProgrammingExerciseFullJava {
  /** An empty `Main`: the empty program. */
  val defaultStartingProgram: ProgrammingState = ProgrammingState.fromRaw(
    """public class Main {
      |  public static void main(String[] args) {
      |  }
      |}
      |""".stripMargin, Java)

  val factory: WorkbookElementFactory[ProgrammingExerciseFullJava] =
    new WorkbookElementFactory[ProgrammingExerciseFullJava]() {
      override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[String] = Set()

      override def fromSerializedElement(
                                          element: WorkbookElementSerializable,
                                          parsedElements: Map[String, WorkbookElement]
                                        ): ProgrammingExerciseFullJava =
        ProgrammingExerciseFullJava(
          element.elementId,
          element.getOptionalElementAs[Option[BeTestSuite]]("testSuite", None),
          element.getOptionalElementAs[ProgrammingState]("startingProgram", defaultStartingProgram),
          element.getOptionalElementAs[Option[LanguageMapContentId]]("hintTask", None),
          element.getOptionalElementAs[Option[LanguageMapContentId]]("instructionText", None),
          element.getOptionalElementAs[Option[ExerciseDataView]]("dataView", None),
          element.getOptionalElementAs[ProgrammingEnvironment]("environment", ProgrammingEnvironment.all)
        )

      override def toSerializableElement(element: ProgrammingExerciseFullJava): WorkbookElementSerializable =
        val base = toFactoryBase(element).withElementAddedAs("testSuite", element.testSuite)
        val withSource = if element.startingProgram == defaultStartingProgram then base
        else base.withElementAddedAs("startingProgram", element.startingProgram)
        val withHint = element.hintTask.fold(withSource)(_ => withSource.withElementAddedAs("hintTask", element.hintTask))
        val withInstruction = element.instructionText.fold(withHint)(_ => withHint.withElementAddedAs("instructionText", element.instructionText))
        val withView = element.dataView.fold(withInstruction)(_ => withInstruction.withElementAddedAs("dataView", element.dataView))
        if element.environment == ProgrammingEnvironment.all then withView else withView.withElementAddedAs("environment", element.environment)
    }
}
