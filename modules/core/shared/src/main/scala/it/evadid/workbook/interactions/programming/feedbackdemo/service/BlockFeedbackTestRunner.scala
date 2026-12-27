package it.evadid.workbook.interactions.programming.feedbackdemo.service

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.workbook.interactions.programming.feedbackdemo.model.{BlockFeedbackPythonTest, BlockFeedbackRequest, PythonRunStatus, PythonRuntimeOutcome, PythonTestResult}
import it.evadid.vm.execution.{ExecutionOutcome, ProgramLogKind, ProgramRunRecord}
import it.evadid.vm.execution.unittest.{AssertionComparison, BeTestResult, ComparisonOperator, ProgramTest, ProgrammingTestRunner, TestFailure}
import it.evadid.vm.state.ProgrammingStateTextBased

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

/** Runs the Python unit tests of a derived test plan, each as a core [[ProgramTest]] on the page's execution worker;
  * hidden tests run only where the configuration allows them.
  */
object BlockFeedbackTestRunner:

  /** One test's run ([[ProgramTest.run]]). */
  private[feedbackdemo] type Runner = BlockFeedbackPythonTest => Future[ProgrammingTestRunner.Result]

  def execute(request: BlockFeedbackRequest, plan: BlockFeedbackTestPlan, executor: ExecutionClient)
      (using ExecutionContext): Future[PythonRuntimeOutcome] =
    val state = ProgrammingStateTextBased.readModule(request.pythonSource, AppLanguage.Python).state
    executeWith(request, plan, test => ProgramTest(test.code).run(state, executor))

  /** Test hook: [[execute]] with `run` in place of the core run. */
  private[feedbackdemo] def executeWith(request: BlockFeedbackRequest, plan: BlockFeedbackTestPlan, run: Runner)
      (using ExecutionContext): Future[PythonRuntimeOutcome] =
    def runAll(tests: Seq[BlockFeedbackPythonTest]): Future[Seq[(BlockFeedbackPythonTest, ProgrammingTestRunner.Result)]] =
      tests.foldLeft(Future.successful(Seq.empty[(BlockFeedbackPythonTest, ProgrammingTestRunner.Result)])) { (done, test) =>
        done.flatMap(results => run(test).map(result => results :+ (test -> result)))
      }

    runAll(plan.visibleTests).flatMap { visible =>
      val visiblePassed = visible.forall(_._2.result == BeTestResult.Passed)
      val runHidden = request.config.runHiddenTests && plan.hiddenTests.nonEmpty &&
        (!request.config.runHiddenOnlyIfVisiblePass || visiblePassed)
      (if runHidden then runAll(plan.hiddenTests) else Future.successful(Nil)).map(hidden => outcome(visible ++ hidden, request.humanLanguage))
    }.recover { case NonFatal(error) => runtimeFailureOutcome(error) }

  private def outcome(results: Seq[(BlockFeedbackPythonTest, ProgrammingTestRunner.Result)], language: HumanLanguage): PythonRuntimeOutcome =
    val programErrors = results.flatMap(_._2.result match
      case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed(_))) => Some(())
      case _ => None)
    val runs = results.flatMap(_._2.run).collect { case run: ProgramRunRecord.Console => run }
    def written(kind: ProgramLogKind) =
      Some(runs.flatMap(_.log.entries.filter(_.kind == kind).map(_.message)).mkString).filter(_.nonEmpty)
    val tests = results.map((test, result) => testResult(test, result, language))
    val firstError = results.iterator.map(_._2).flatMap(found => found.result match
      case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed(message))) => Some(programError(found).getOrElse(message))
      case _ => None).nextOption()
    PythonRuntimeOutcome(
      tests = tests,
      runStatus = Some(
        if programErrors.nonEmpty then PythonRunStatus.RuntimeError
        else if tests.exists(!_.passed) then PythonRunStatus.Failed
        else PythonRunStatus.Success),
      normalizedScore = Some(if tests.isEmpty then 1.0 else tests.count(_.passed).toDouble / tests.size),
      runtimeError = firstError,
      stdout = written(ProgramLogKind.Output),
      stderr = written(ProgramLogKind.Error))

  /** The program's error as the test's run recorded it, with the frames of the learner's code. */
  private def programError(result: ProgrammingTestRunner.Result): Option[String] =
    result.run.collect { case ProgramRunRecord.Console(_, ExecutionOutcome.Failed(message), _, _) => message }

  private def testResult(test: BlockFeedbackPythonTest, result: ProgrammingTestRunner.Result, language: HumanLanguage): PythonTestResult =
    val actual = result.result match
      case BeTestResult.Passed => "OK"
      case BeTestResult.Failed(TestFailure.Assertion) => result.comparison.fold("Assertion failed")(_.actual)
      case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Failed(message))) => s"Runtime error: ${programError(result).getOrElse(message)}"
      case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.LimitExceeded)) => "Runtime error: execution limit exceeded"
      case BeTestResult.Failed(TestFailure.Program(ExecutionOutcome.Unrunnable(reason))) => s"Runtime error: $reason"
      case BeTestResult.Failed(TestFailure.Program(other)) => s"Runtime error: $other"
    PythonTestResult(
      name = test.name,
      passed = result.result == BeTestResult.Passed,
      expected = result.comparison.filter(_ => result.result != BeTestResult.Passed).fold("Test should pass")(expected(_, language)),
      actual = actual,
      message = Some(hint(test, language)))

  /** What a failed comparison expected of the actual value: the value itself for `==`, else the relation the actual
    * value should have to it.
    */
  private def expected(comparison: AssertionComparison, language: HumanLanguage): String =
    val isGerman = language == AppLanguage.German
    val left = comparison.expectedLeft
    val relation = comparison.operator match
      case ComparisonOperator.Eq => ""
      case ComparisonOperator.NotEq => "!= "
      case ComparisonOperator.Lt => if left then "> " else "< "
      case ComparisonOperator.LtE => if left then ">= " else "<= "
      case ComparisonOperator.Gt => if left then "< " else "> "
      case ComparisonOperator.GtE => if left then "<= " else ">= "
      case ComparisonOperator.Is => "is "
      case ComparisonOperator.IsNot => "is not "
      case ComparisonOperator.In => if !left then "in " else if isGerman then "enthält " else "contains "
      case ComparisonOperator.NotIn => if !left then "not in " else if isGerman then "enthält nicht " else "does not contain "
    relation + comparison.expected

  private def runtimeFailureOutcome(error: Throwable): PythonRuntimeOutcome =
    val fallbackMessage = Option(error.getMessage).getOrElse("Python runtime failure")
    PythonRuntimeOutcome(
      tests = Seq(
        PythonTestResult(
          name = "python-runtime",
          passed = false,
          expected = "Python runtime must start",
          actual = s"Runtime error: $fallbackMessage",
          message = Some(s"Failed to execute tests: $fallbackMessage")
        )
      ),
      runStatus = Some(PythonRunStatus.RuntimeError),
      normalizedScore = Some(0.0),
      runtimeError = Some(fallbackMessage),
      stdout = None,
      stderr = None
    )

  /** What the test checks, from its assert line, with the test's own hint in `language` where it has one. */
  private def hint(test: BlockFeedbackPythonTest, language: HumanLanguage): String =
    val code = Option(test.code).getOrElse("").trim
    val isGerman = language == AppLanguage.German

    val hintOpt = (if isGerman then test.hintDE.orElse(test.hint) else test.hint)
      .map(_.trim).filter(_.nonEmpty)

    val AssertEq = "(?i)^assert\\s+(.+?)\\s*==\\s*(.+)$".r
    val AssertIn = "(?i)^assert\\s+(.+?)\\s+in\\s+(.+)$".r
    val AssertRaw = "(?i)^assert\\s+(.+)$".r

    val base =
      code match
        case AssertEq(left, right) =>
          if isGerman then s"Prüft, dass $left gleich $right ist."
          else s"Checks that $left equals $right."
        case AssertIn(left, right) =>
          if isGerman then s"Prüft, dass $left in $right liegt."
          else s"Checks that $left is in $right."
        case AssertRaw(expr) =>
          if isGerman then s"Prüft, dass $expr wahr ist."
          else s"Checks that $expr is true."
        case _ =>
          if isGerman then "Prüft das erwartete Ergebnis für diesen Fall."
          else "Checks the expected result for this case."

    hintOpt match
      case Some(h) =>
        if h == base then base
        else if isGerman then s"$base Hinweis: $h"
        else s"$base Hint: $h"
      case _ => base
