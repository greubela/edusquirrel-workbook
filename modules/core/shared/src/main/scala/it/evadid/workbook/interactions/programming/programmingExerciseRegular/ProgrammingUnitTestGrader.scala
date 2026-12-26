package it.evadid.workbook.interactions.programming.programmingExerciseRegular


import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.unittest.{BeTestResult, ProgramTest, ProgramTestRun, ProgrammingTestRunner}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramTestAnnotator, ProgrammingTestGrader}
import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.*

import java.time.Instant
import scala.concurrent.Future
import scala.util.Try
import scala.util.control.NonFatal

/** With `sharedProgram`, tests can call `run_function("draw_side", [20])` using the
  * translated Python name. Each call initializes fresh module state. `run_program()` runs the entry point.
  * For either call, `trace_calls=True` records the called functions during that entry point. Each
  * record gives its name, its parent's record index (or None), and its half-open range of commands.
  * Up to eight numeric arguments are available together in `arguments`, otherwise it is None.
  * `recursiveCallCount` counts calls to a function already active in the same stack.
  */
case class ProgrammingUnitTestGrader(testId: String, pythonTestCode: String,
    importance: GradingImportance = GradingImportance.REQUIRED_TEST,
    publicDescription: Option[LanguageMapContentId] = None,
    override val publishProgramObservation: Boolean = false,
    publishInvocationArguments: Boolean = false,
    publishCommandComparison: Boolean = false,
    sharedProgram: Boolean = false,
    drawingTest: Option[DrawingTest] = None)
  extends ProgrammingTestGrader {
  def persistedType: String = ProgrammingUnitTestGrader.codec.persistedType

  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")
  require(!publishCommandComparison || publishInvocationArguments, "A public command comparison requires its invocation arguments.")
  require(drawingTest.isEmpty || sharedProgram, "A drawing test needs a shared program invocation.")

  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  /** The test run this grader grades: its code, and what the run observes as far as the grader publishes it. */
  lazy val test: ProgramTest = {
    val published = importance != GradingImportance.HIDDEN_TEST
    ProgramTest(pythonTestCode, sharedProgram, observeProgram = publishProgramObservation && published,
      observeInvocation = publishInvocationArguments && published, observeComparison = publishCommandComparison && published,
      collectDrawing = drawingTest.isDefined,
      checkDrawingUsesRecursion = drawingTest.exists {
        case DrawingTest.Matches(_, true) => true
        case _ => false
      },
      drawingOwner = drawingTest.collect { case DrawingTest.DrawnBy(name) => name })
  }

  /** The test runs as an annotation of the answer ([[ProgramTestAnnotator]]), which the answer's session records. */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramTestAnnotator())

  override protected def handleGrading(state: ProgrammingState, contextInformation: ExecutionContextInformation): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  /** Grades the answer's run of [[test]]: recorded, else requested now (also anew after a failed run). */
  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = {
    val run = evidence.annotations.fold(Future.failed[ProgramTestRun](SerializedException("The test run cannot be read here"))) {
      _.annotation(ProgramTestRunFormat, AnnotationRequest.RunTest(test), force = true)
    }
    val graded = run.flatMap(recorded => recorded.result.fold(Future.failed(SerializedException("The test run has no result")))(result =>
      Future.successful(gradeResult(state, result))))
    contextInformation.languageTexts.fold(graded)(texts => graded.flatMap(described(_, texts)))
  }

  /** Runs [[test]] on `state` with `executor` and grades it, without recording the run; a run that reached no verdict
    * grades as [[GradingStatus.TestError]].
    */
  def gradeState(state: ProgrammingState, executor: ExecutionClient): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    test.run(state, executor).map(gradeResult(state, _)).recover { case NonFatal(error) =>
      GradingResult[ProgrammingState, AdditionalProgrammingTestInfo](this, state,
        GradingStatus.TestError(SerializedException(Option(error.getMessage).getOrElse(error.toString))), None, None, Instant.now())
    }

  /** The grading of `result`, a run of [[test]] on `state`. */
  private def gradeResult(state: ProgrammingState, result: ProgrammingTestRunner.Result): GradingResult[ProgrammingState, AdditionalProgrammingTestInfo] = {
    val status = result.result match {
      case BeTestResult.Passed => drawingTest.fold[GradingStatus](GradingStatus.Correct)(_.grade(result))
      case BeTestResult.Failed(_) => GradingStatus.Incorrect
    }
    val invocation = result.testInvocation.filter(_ => publishInvocationArguments && !status.isCorrect && importance != GradingImportance.HIDDEN_TEST)
    val info = Option.when(result.programObservation.nonEmpty || invocation.nonEmpty)(
      AdditionalProgrammingTestInfo(LanguageMap.empty[HumanLanguage], result.programObservation, invocation))
    GradingResult[ProgrammingState, AdditionalProgrammingTestInfo](this, state, status, None, info, Instant.now())
  }

  def gradeState(state: ProgrammingState, executor: ExecutionClient, texts: ObservableValue[LanguageTexts]):
  Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    gradeState(state, executor).flatMap(described(_, texts))

  /** `result` with the test's public description, where it shows one: not for hidden tests, and only for a result that
    * passed or failed.
    */
  private def described(result: GradingResult[ProgrammingState, AdditionalProgrammingTestInfo], texts: ObservableValue[LanguageTexts]):
  Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = {
    val description = publicDescription.filter(_ => importance != GradingImportance.HIDDEN_TEST &&
      Set[GradingStatus](GradingStatus.Correct, GradingStatus.Incorrect, GradingStatus.PartiallyCorrect).contains(result.gradingStatus))
    description.fold(Future.successful(result)) { id =>
      texts.currentValueOrWaitForUpdate.map(_.translations(id).fold(result) { description =>
        val info = AdditionalProgrammingTestInfo.fromPublicDescription(description).map { described =>
          described.copy(programObservation = result.additionalData.flatMap(_.programObservation),
            testInvocation = result.additionalData.flatMap(_.testInvocation))
        }.orElse(result.additionalData)
        result.copy(additionalData = info)
      }).recover { case NonFatal(_) => result }
    }
  }
}

object ProgrammingUnitTestGrader {
  enum DrawingTest derives ReadWriter {
    case Matches(target: TurtleGraphic, requireRecursion: Boolean = false)
    case DrawnBy(function: String)

    private[programmingExerciseRegular] def grade(result: ProgrammingTestRunner.Result): GradingStatus =
      result.drawing.fold[GradingStatus](GradingStatus.TestError("The test returned no drawing.")) { commands =>
        this match {
          case DrawnBy(_) =>
            if TurtleGraphic.drawnOnlyWithin(commands, result.drawingOwnerRanges) then GradingStatus.Correct else GradingStatus.Incorrect
          case Matches(target, requireRecursion) =>
            def compare(graphic: TurtleGraphic) = TurtleGradingLogic.gradingStatus(graphic, target, TurtleDrawingPolicy.Coverage)

            val status = compare(TurtleGraphic(commands))
            if !status.isCorrect || !requireRecursion then status
            else result.drawingWithoutRecursion match {
              case Some(other) if compare(TurtleGraphic(other)).isCorrect => GradingStatus.Incorrect
              case Some(_) => GradingStatus.Correct
              case None => GradingStatus.NotFinished
            }
        }
      }
  }

  lazy val codec: WorkbookInteractionGrader.Codec[ProgrammingUnitTestGrader] = WorkbookInteractionGrader.codec("ProgrammingUnitTestGrader")
  private[evadid] val SampleTestId = "python-assertions"

  private case class Payload(testId: String, pythonTestCode: String,
      importance: GradingImportance = GradingImportance.REQUIRED_TEST,
      publicDescription: Option[LanguageMapContentId] = None,
      publishProgramObservation: Boolean = false,
      publishInvocationArguments: Boolean = false,
      publishCommandComparison: Boolean = false,
      sharedProgram: Boolean = false,
      drawingTest: Option[DrawingTest] = None) derives ReadWriter

  given ReadWriter[ProgrammingUnitTestGrader] = readwriter[ujson.Value].bimap(
    grader => writeJs(Payload(grader.testId, grader.pythonTestCode, grader.importance, grader.publicDescription,
      grader.publishProgramObservation, grader.publishInvocationArguments, grader.publishCommandComparison, grader.sharedProgram,
      grader.drawingTest)),
    value => {
      val fields = value.obj.toMap
      require(fields.get("serializedType").forall(_ == ujson.Str(codec.persistedType)),
        "Unexpected programming grader type.")
      val payload = {
        require(fields.keySet.subsetOf(Set("testId", "pythonTestCode", "importance", "publicDescription",
          "publishProgramObservation", "publishInvocationArguments", "publishCommandComparison", "sharedProgram",
          "drawingTest", "serializedType")),
          "Unexpected programming test fields.")
        require(fields.get("publishProgramObservation").forall(_.boolOpt.isDefined),
          "Publishing a program observation requires a boolean setting.")
        require(fields.get("publishInvocationArguments").forall(_.boolOpt.isDefined),
          "Publishing invocation arguments requires a boolean setting.")
        require(fields.get("publishCommandComparison").forall(_.boolOpt.isDefined),
          "Publishing command comparisons requires a boolean setting.")
        JsonText.read[Payload](ujson.Obj.from(fields - "serializedType"))
      }
      ProgrammingUnitTestGrader(payload.testId, payload.pythonTestCode, payload.importance, payload.publicDescription,
        payload.publishProgramObservation, payload.publishInvocationArguments, payload.publishCommandComparison, payload.sharedProgram,
        payload.drawingTest)
    })
}
