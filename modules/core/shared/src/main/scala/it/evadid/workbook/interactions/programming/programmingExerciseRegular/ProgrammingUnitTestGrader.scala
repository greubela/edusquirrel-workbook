package it.evadid.workbook.interactions.programming.programmingExerciseRegular


import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.LanguageTexts
import it.evadid.core.datastructures.state.observable.ObservableValue
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.conversion.printing.NumberText
import it.evadid.vm.execution.{ExecutionOutcome, ProgramEntry, ProgramRunRecord}
import it.evadid.vm.execution.unittest.{BeTestResult, ProgramTest, ProgramTestRun, ProgrammingTestRunner, TestFailure}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.abstractions.grading.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.types.StringLiteral
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader.DrawingTest
import it.evadid.workbook.interactions.programming.{AdditionalProgrammingTestInfo, ProgramTestAnnotator, ProgrammingTestGrader}
import it.evadid.workbook.abstractions.annotation.{AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTestRunFormat
import it.evadid.workbook.abstractions.ExecutionContextInformation
import upickle.default.*

import scala.concurrent.Future
import scala.util.Try
import scala.util.control.NonFatal

/** With `sharedProgram`, tests can call `run_function("draw_side", [20])` using the
  * translated Python name. Each call initializes fresh module state. `run_program()` runs the test's [[entry]]: the
  * program from its start (`run_program(main=…)` from another main method), or the call `entry` names, which needs
  * `sharedProgram`. `run_program(lines=[…])` gives the run input lines, which also needs `sharedProgram`, as an unshared
  * program runs before the test without input.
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
    drawingTest: Option[DrawingTest] = None,
    entry: ProgramEntry = ProgramEntry.start)
  extends ProgrammingTestGrader {
  def persistedName: String = ProgrammingUnitTestGrader.codec.persistedName

  require(testId != null && testId.nonEmpty && testId == testId.trim, "A programming test needs a nonempty ID.")
  require(!publishCommandComparison || publishInvocationArguments, "A public command comparison requires its invocation arguments.")
  require(drawingTest.isEmpty || sharedProgram, "A drawing test needs a shared program invocation.")
  require(entry.isInstanceOf[ProgramEntry.Startup] || sharedProgram, "A test entering at a call needs the shared program.")

  override val runningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY
  override val gradingEntity = FeedbackEntity.TestEntity

  /** The test run this grader grades: its code, and what the run observes as far as the grader publishes it. */
  lazy val test: ProgramTest = {
    val published = importance != GradingImportance.HIDDEN_TEST
    ProgramTest(pythonTestCode, sharedProgram, observeProgram = publishProgramObservation && published,
      observeInvocation = publishInvocationArguments && published, observeComparison = publishCommandComparison && published,
      collectDrawing = drawingTest.isDefined,
      drawingOwner = drawingTest.collect { case DrawingTest.DrawnBy(name) => name }, entry = entry)
  }

  /** The test runs as an annotation of the answer ([[ProgramTestAnnotator]]), which the answer's session records. */
  override val annotators: Seq[WorkbookInteractionAnnotator[ProgrammingState, ?]] = List(ProgramTestAnnotator())

  override protected def handleGrading(state: ProgrammingState, contextInformation: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] =
    handleGrading(state, GradingEvidence.none[ProgrammingState], contextInformation)

  /** Grades the answer's run of [[test]]: recorded, else requested now (also anew after a failed run). */
  override protected def handleGrading(state: ProgrammingState, evidence: GradingEvidence[ProgrammingState],
      contextInformation: ExecutionContextInformation): Future[Assessment[AdditionalProgrammingTestInfo]] = {
    val run = evidence.annotations.fold(Future.failed[ProgramTestRun](SerializedException("The test run cannot be read here"))) {
      _.annotation(ProgramTestRunFormat, AnnotationRequest.RunTest(test), force = true)
    }
    val graded = run.flatMap(recorded => recorded.result.fold(Future.failed(SerializedException("The test run has no result")))(result =>
      Future.successful(gradeResult(state, result))))
    contextInformation.languageTexts.fold(graded)(texts => graded.flatMap(described(_, texts)))
  }

  /** Runs [[test]] on `state` with `executor` and grades it, without recording the run; a run that reached no verdict
    * fails the future.
    */
  def gradeState(state: ProgrammingState, executor: ExecutionClient): Future[Assessment[AdditionalProgrammingTestInfo]] =
    test.run(state, executor).map(gradeResult(state, _))

  /** The grading of `result`, a run of [[test]] on `state`. */
  private def gradeResult(state: ProgrammingState, result: ProgrammingTestRunner.Result): Assessment[AdditionalProgrammingTestInfo] = {
    val status = result.result match {
      case BeTestResult.Passed => drawingTest.fold(Verdict.Correct)(_.grade(result))
      case BeTestResult.Failed(_) => Verdict.Incorrect
    }
    val published = importance != GradingImportance.HIDDEN_TEST
    val invocation = result.testInvocation.filter(_ => publishInvocationArguments && !status.isCorrect && published)
    val comparison = result.comparison.filter(_ => published)
    val failure = Option.when(published)(programFailure(result)).flatten
    val info = Option.when(result.programObservation.nonEmpty || invocation.nonEmpty || comparison.nonEmpty || failure.nonEmpty)(
      AdditionalProgrammingTestInfo(LanguageMap.empty[HumanLanguage], result.programObservation, invocation, comparison, failure))
    Assessment(status, None, info)
  }

  /** The error the program of `result` stopped with, as its run recorded it (with the frames of the learner's code),
    * else as the outcome states it.
    */
  private def programFailure(result: ProgrammingTestRunner.Result): Option[String] = result.result match {
    case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed(message))) =>
      Some(result.run.collect { case ProgramRunRecord.Console(_, ExecutionOutcome.Failed(recorded), _, _, _) => recorded }.getOrElse(message))
    case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.LimitExceeded)) => Some("Execution limit exceeded")
    case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(reason))) => Some(reason.technical)
    case BeTestResult.Failed(TestFailure.Program(other)) => Some(other.toString)
    case _ => None
  }

  def gradeState(state: ProgrammingState, executor: ExecutionClient, texts: ObservableValue[LanguageTexts]):
  Future[Assessment[AdditionalProgrammingTestInfo]] =
    gradeState(state, executor).flatMap(described(_, texts))

  /** `result` with the test's public description, where it shows one: not for hidden tests. */
  private def described(result: Assessment[AdditionalProgrammingTestInfo], texts: ObservableValue[LanguageTexts]):
  Future[Assessment[AdditionalProgrammingTestInfo]] = {
    val description = publicDescription.filter(_ => importance != GradingImportance.HIDDEN_TEST)
    description.fold(Future.successful(result)) { id =>
      texts.currentValueOrWaitForUpdate.map(_.translations(id).fold(result) { description =>
        val info = AdditionalProgrammingTestInfo.fromPublicDescription(description).map { described =>
          described.copy(programObservation = result.data.flatMap(_.programObservation),
            testInvocation = result.data.flatMap(_.testInvocation), comparison = result.data.flatMap(_.comparison),
            programFailure = result.data.flatMap(_.programFailure))
        }.orElse(result.data)
        result.copy(data = info)
      }).recover { case NonFatal(_) => result }
    }
  }
}

object ProgrammingUnitTestGrader {

  /** Test code that `function` returns each case's second value for its arguments, both as Python writes them
    * (`"[3, 8]" -> "3"`), for a program run in its shared form.
    */
  def returnsCode(function: String, cases: (String, String)*): String =
    s"assert [run_function(\"$function\", arguments)[\"value\"] for arguments in " +
      s"[${cases.map(_._1).mkString(", ")}]] == [${cases.map(_._2).mkString(", ")}]"
  /** The test that the program, run from its entry with the input `lines` (none by default), prints `expected`
    * (trailing line breaks aside); a failure shows the expected and the printed text as the failed comparison.
    */
  def printing(testId: String, expected: String, importance: GradingImportance = GradingImportance.REQUIRED_TEST,
      publicDescription: Option[LanguageMapContentId] = None, lines: Seq[String] = Nil): ProgrammingUnitTestGrader = {
    val input = Option.when(lines.nonEmpty)(lines.map(StringLiteral.quote).mkString("lines=[", ", ", "]")).getOrElse("")
    val code = s"""assert run_program($input)["output"].rstrip("\\n") == ${StringLiteral.quote(expected)}.rstrip("\\n")"""
    ProgrammingUnitTestGrader(testId, code, importance, publicDescription, sharedProgram = lines.nonEmpty)
  }

  /** What a test asks of the drawing of its one run besides its assertions. What a call draws is a shape test's
    * ([[it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader]] with its entry).
    */
  enum DrawingTest derives ReadWriter {
    /** Everything the run draws, the function `function` draws, within its calls. */
    case DrawnBy(function: String)

    /** The verdict on the drawing of `result`; it fails where the test returned none to judge. */
    private[programmingExerciseRegular] def grade(result: ProgrammingTestRunner.Result): Verdict =
      result.drawing.fold(throw SerializedException("The test returned no drawing.")) { commands =>
        this match {
          case DrawnBy(_) =>
            if TurtleGraphic.drawnOnlyWithin(commands, result.drawingOwnerRanges) then Verdict.Correct else Verdict.Incorrect
        }
      }
  }

  /** A test of the calls a run from `entry` makes: it calls the program's function `function` (by its Python name)
    * `total` times, the entry's own call included, and its first calls of it pass `first`, in this order. The run
    * traces the calls of the program's own functions (`trace_calls=True`), so the test needs no drawing: a recursive
    * function shows its recursion by its first calls (`koch(135, 3)` calls `koch(45, 2)`, then `koch(15, 1)`) and by
    * their number.
    */
  def calls(testId: String, entry: ProgramEntry, function: String, total: Int, first: Seq[Seq[Double]],
      importance: GradingImportance = GradingImportance.REQUIRED_TEST,
      publicDescription: Option[LanguageMapContentId] = None): ProgrammingUnitTestGrader = {
    require(first.size <= total, "A call test expects at most as many first calls as calls.")
    val expected = first.map(_.map(NumberText(_)).map(_ + ",").mkString("(", " ", ")"))
    ProgrammingUnitTestGrader(testId,
      s"""assert (len(calls := [call["arguments"] for call in run_program(trace_calls=True)["calls"] if call["name"] == "$function"])
         |        == $total and calls[:${first.size}] == [${expected.mkString(", ")}])""".stripMargin,
      importance, publicDescription, sharedProgram = true, entry = entry)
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
      drawingTest: Option[DrawingTest] = None,
      entry: ProgramEntry = ProgramEntry.start) derives ReadWriter

  given ReadWriter[ProgrammingUnitTestGrader] = readwriter[ujson.Value].bimap(
    grader => writeJs(Payload(grader.testId, grader.pythonTestCode, grader.importance, grader.publicDescription,
      grader.publishProgramObservation, grader.publishInvocationArguments, grader.publishCommandComparison, grader.sharedProgram,
      grader.drawingTest, grader.entry)),
    value => {
      val fields = value.obj.toMap
      require(fields.get("$type").forall(_ == ujson.Str(codec.persistedName)),
        "Unexpected programming grader type.")
      val payload = {
        require(fields.keySet.subsetOf(Set("testId", "pythonTestCode", "importance", "publicDescription",
          "publishProgramObservation", "publishInvocationArguments", "publishCommandComparison", "sharedProgram",
          "drawingTest", "entry", "$type")),
          "Unexpected programming test fields.")
        require(fields.get("publishProgramObservation").forall(_.boolOpt.isDefined),
          "Publishing a program observation requires a boolean setting.")
        require(fields.get("publishInvocationArguments").forall(_.boolOpt.isDefined),
          "Publishing invocation arguments requires a boolean setting.")
        require(fields.get("publishCommandComparison").forall(_.boolOpt.isDefined),
          "Publishing command comparisons requires a boolean setting.")
        JsonText.read[Payload](ujson.Obj.from(fields - "$type"))
      }
      ProgrammingUnitTestGrader(payload.testId, payload.pythonTestCode, payload.importance, payload.publicDescription,
        payload.publishProgramObservation, payload.publishInvocationArguments, payload.publishCommandComparison, payload.sharedProgram,
        payload.drawingTest, payload.entry)
    })
}
