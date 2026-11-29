package it.evadid.workbook.interactions.programming.programmingExerciseRegular


import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.unittest.ProgramForUnitTestExecution
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.control.LanguageMapIdResolver
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.SerializedException
import it.evadid.vm.test.{BeTestResult, ProgrammingTestRunner}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseWithLlmScaffoldingAndGrading
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat}
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic, TurtleGraphic}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgrammingTestGrader}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.*

import java.time.Instant
import scala.concurrent.Future
import scala.util.Try
import scala.util.control.NonFatal

/** With `sharedProgramEnvironment`, tests can call `run_function("draw_side", [20])` using the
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
                                     sharedProgramEnvironment: Option[ProgrammingEnvironment] = None,
                                     drawingTest: Option[DrawingTest] = None)
  extends ProgrammingTestGrader {
  def persistedType: String = ProgrammingUnitTestGrader.codec.persistedType

  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")
  require(!publishCommandComparison || publishInvocationArguments, "A public command comparison requires its invocation arguments.")
  require(drawingTest.isEmpty || sharedProgramEnvironment.nonEmpty, "A drawing test needs a shared program invocation.")

  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  override def inEnvironment(environment: ProgrammingEnvironment): ProgrammingUnitTestGrader =
    if sharedProgramEnvironment.isDefined then copy(sharedProgramEnvironment = Some(environment)) else this

  override protected def handleGrading(state: ProgrammingState, contextInformation: ExecutionContextInformation): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = {

    if (contextInformation.languageMapIdResolver.isEmpty) {
      gradeState(state, contextInformation.availableExecutionClients)
    } else {
      gradeState(state, contextInformation.availableExecutionClients, contextInformation.languageMapIdResolver.get)
    }

  }

  def gradeState(state: ProgrammingState, clients: Seq[ExecutionClient]): Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] = {
    val evaluation = Future {
      sharedProgramEnvironment match {
        case Some(environment) => ProgramForUnitTestExecution.fromSharedExpression(state, environment)
        case None => ProgramForUnitTestExecution.fromState(state)
      }
    }.flatMap {
      case Right(program) => ProgrammingTestRunner.execute(program, pythonTestCode, clients,
        observeProgram = publishProgramObservation && importance != GradingImportance.HIDDEN_TEST,
        observeInvocation = publishInvocationArguments && importance != GradingImportance.HIDDEN_TEST,
        observeComparison = publishCommandComparison && importance != GradingImportance.HIDDEN_TEST,
        collectDrawing = drawingTest.isDefined,
        checkDrawingUsesRecursion = drawingTest.exists {
          case DrawingTest.Matches(_, true) => true
          case _ => false
        },
        drawingOwner = drawingTest.collect { case DrawingTest.DrawnBy(name) => name })
      case Left(error) => Future.successful(ProgrammingTestRunner.Result(BeTestResult.Error(error.message)))
    }
    evaluation.map { result =>
      val status = result.result match {
        case BeTestResult.Passed => drawingTest.fold[GradingStatus](GradingStatus.Correct)(_.grade(result))
        case BeTestResult.Failed => GradingStatus.Incorrect
        case BeTestResult.Error(message) => GradingStatus.TestError(SerializedException(message))
      }
      val invocation = result.testInvocation.filter(_ => publishInvocationArguments && !status.isCorrect && importance != GradingImportance.HIDDEN_TEST)
      val info = Option.when(result.programObservation.nonEmpty || invocation.nonEmpty)(
        AdditionalProgrammingTestInfo(LanguageMap.empty[HumanLanguage], result.programObservation, invocation))
      GradingResult[ProgrammingState, AdditionalProgrammingTestInfo](this, state, status, None, info, Instant.now())
    }
  }

  def gradeState(state: ProgrammingState, clients: Seq[ExecutionClient], resolver: LanguageMapIdResolver):
  Future[GradingResult[ProgrammingState, AdditionalProgrammingTestInfo]] =
    gradeState(state, clients).flatMap { result =>
      val described = publicDescription.filter(_ => importance != GradingImportance.HIDDEN_TEST &&
        Set[GradingStatus](GradingStatus.Correct, GradingStatus.Incorrect, GradingStatus.PartiallyCorrect).contains(result.gradingStatus))
      described.fold(Future.successful(result)) { id =>
        val resolution = Try(Option(resolver).flatMap(value => Option(value.resolveTranslations(id)))).toOption.flatten
        resolution.fold(Future.successful(result))(_.map { description =>
          val info = AdditionalProgrammingTestInfo.fromPublicDescription(description).map { described =>
            described.copy(programObservation = result.additionalData.flatMap(_.programObservation),
              testInvocation = result.additionalData.flatMap(_.testInvocation))
          }.orElse(result.additionalData)
          result.copy(additionalData = info)
        }.recover { case NonFatal(_) => result })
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
            def compare(graphic: TurtleGraphic) = TurtleGradingLogic.compare(graphic, target, TurtleDrawingPolicy.Coverage).gradingStatus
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
                             sharedProgramEnvironment: Option[ProgrammingEnvironment] = None,
                             drawingTest: Option[DrawingTest] = None) derives ReadWriter

  given ReadWriter[ProgrammingUnitTestGrader] = readwriter[ujson.Value].bimap(
    grader => writeJs(Payload(grader.testId, grader.pythonTestCode, grader.importance, grader.publicDescription,
      grader.publishProgramObservation, grader.publishInvocationArguments, grader.publishCommandComparison, grader.sharedProgramEnvironment,
      grader.drawingTest)),
    value => {
      val fields = value.obj.toMap
      require(fields.get("serializedType").forall(_ == ujson.Str(codec.persistedType)),
        "Unexpected programming grader type.")
      val payload = {
        require(fields.keySet.subsetOf(Set("testId", "pythonTestCode", "importance", "publicDescription",
          "publishProgramObservation", "publishInvocationArguments", "publishCommandComparison", "sharedProgramEnvironment",
          "drawingTest", "serializedType")),
          "Unexpected programming test fields.")
        require(fields.get("publishProgramObservation").forall(_.boolOpt.isDefined),
          "Publishing a program observation requires a boolean setting.")
        require(fields.get("publishInvocationArguments").forall(_.boolOpt.isDefined),
          "Publishing invocation arguments requires a boolean setting.")
        require(fields.get("publishCommandComparison").forall(_.boolOpt.isDefined),
          "Publishing command comparisons requires a boolean setting.")
        read[Payload](ujson.Obj.from(fields - "serializedType"))
      }
      ProgrammingUnitTestGrader(payload.testId, payload.pythonTestCode, payload.importance, payload.publicDescription,
        payload.publishProgramObservation, payload.publishInvocationArguments, payload.publishCommandComparison, payload.sharedProgramEnvironment,
        payload.drawingTest)
    })
}
