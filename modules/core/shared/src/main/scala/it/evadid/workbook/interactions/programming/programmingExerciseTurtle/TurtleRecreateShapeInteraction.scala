package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.workbook.interactions.programming.{ProgramTraceAnnotator, ProgramTransformationsAnnotator}
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment, ProgrammingLibrary}
import it.evadid.vm.test.BeTestSuite
import it.evadid.workbook.interactions.programming.{ProgrammingExerciseEnvironment, ProgrammingTestGrader}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.util.io.Serializer
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, *}
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingHintScaffolder
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateTurtleDidacticConfig.defaultDidacticConfig
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleRecreateShapeInteraction.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.snap.ProgrammingEditorPalette
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.core.util.io.serializer.*
import it.evadid.workbook.history.InteractionHistory
import upickle.default.*

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
case class TurtleRecreateShapeInteraction
(
  override val elementId: String,
  initProgram: ProgrammingState,
  desiredResult: TurtleGraphic,
  comparisonPolicy: TurtleDrawingPolicy = TurtleDrawingPolicy.Strokes,
  customExerciseConfig: Option[RecreateTurtleDidacticConfig] = Some(defaultDidacticConfig),
  structureTests: Seq[ProgramStructureGrader] = Seq.empty,
  instructionText: Option[LanguageMapContentId] = None,
  environment: ProgrammingEnvironment = TurtleRecreateShapeInteraction.defaultEnvironment,
  testSuite: Option[BeTestSuite] = None
) extends WorkbookInteractionElement[TurtleRecreateShapeInteractionFormat.type] with ProgrammingExerciseEnvironment {

  /** The starting program uses the environment's libraries (turtle and console output by default), so every editor
    * offers them from the start. */
  override val defaultValue: ProgrammingState = initProgram.withDependencies(KnownDependencies.ofLibraries(environment))

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
  override val associatedFactory: WorkbookElementFactory[TurtleRecreateShapeInteraction] = TurtleRecreateShapeInteraction.factory

  def exerciseConfig: RecreateTurtleDidacticConfig = customExerciseConfig.getOrElse(RecreateTurtleDidacticConfig.defaultDidacticConfig)

  override val gradingElements: Seq[WorkbookInteractionGrader[ProgrammingState, AdditionalProgrammingTestInfo]] =
    ProgrammingTestGrader.inEnvironment(List(RecreateShapeGrader(desiredResult, REQUIRED_TEST, elementId + "-grader", comparisonPolicy)) ++
      TurtleCommandUsageGrader.forLimits(elementId, exerciseConfig.maxCommandUsage) ++ structureTests ++ testSuite.toList.flatMap(_.graders), environment)
  override val annotationElements = List(ProgramTraceAnnotator(environment), ProgramTransformationsAnnotator(environment))
  override def withShownEditsCommitted(value: InteractionStateType) = ProgrammingState.withShownEditsCommitted(value)
  /** The hint button asks about the current program against the public task text. */
  override val scaffoldingElement: Option[ProgrammingHintScaffolder] = instructionText.map(task => new ProgrammingHintScaffolder(
    ProgrammingHintScaffolder.Exercise(defaultValue, gradingElements), task))

}

object TurtleRecreateShapeInteraction  {
  /** Turtle graphics and console output. */
  val defaultEnvironment: ProgrammingEnvironment = ProgrammingEnvironment.of(ProgrammingLibrary.Turtle, ProgrammingLibrary.System)

  val factory: WorkbookElementFactory[TurtleRecreateShapeInteraction] = new SimpleWorkbookElementFactory[TurtleRecreateShapeInteraction]() {
    override protected val constructorFieldOrder = List("elementId", "initProgram", "desiredResult", "comparisonPolicy", "customExerciseConfig", "structureTests", "instructionText", "environment", "testSuite")

    override def finishSerialization(baseElement: WorkbookElementSerializable, element: TurtleRecreateShapeInteraction): WorkbookElementSerializable = {
      val serialized = baseElement
        .withElementAddedAs("initProgram", element.initProgram)
        .withElementAddedAs("desiredResult", element.desiredResult)
        .withElementAddedAs("customExerciseConfig", element.customExerciseConfig)
        .withElementAddedAs("structureTests", element.structureTests)
        .withElementAddedAs("instructionText", element.instructionText)
      val withPolicy = if element.comparisonPolicy == TurtleDrawingPolicy.Strokes then serialized
        else serialized.withElementAddedAs("comparisonPolicy", element.comparisonPolicy)
      val withEnvironment = if element.environment == defaultEnvironment then withPolicy
        else withPolicy.withElementAddedAs("environment", element.environment)
      if element.testSuite.isEmpty then withEnvironment else withEnvironment.withElementAddedAs("testSuite", element.testSuite)
    }

    override def finishDeserialization(serialized: WorkbookElementSerializable): TurtleRecreateShapeInteraction =
      TurtleRecreateShapeInteraction(
        serialized.elementId,
        serialized.getElementAs[ProgrammingState]("initProgram"),
        serialized.getElementAs[TurtleGraphic]("desiredResult"),
        serialized.getOptionalElementAs[TurtleDrawingPolicy]("comparisonPolicy", TurtleDrawingPolicy.Strokes),
        serialized.getOptionalElementAs[Option[RecreateTurtleDidacticConfig]]("customExerciseConfig", None),
        serialized.getElementAs[Seq[ProgramStructureGrader]]("structureTests"),
        serialized.getElementAs[Option[LanguageMapContentId]]("instructionText"),
        serialized.getOptionalElementAs[ProgrammingEnvironment]("environment", defaultEnvironment),
        serialized.getOptionalElementAs[Option[BeTestSuite]]("testSuite", None),
      )
  }
}
