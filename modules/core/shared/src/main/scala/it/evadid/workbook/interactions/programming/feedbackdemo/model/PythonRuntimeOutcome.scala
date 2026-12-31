package it.evadid.workbook.interactions.programming.feedbackdemo.model

import it.evadid.vm.execution.unittest.{AssertionComparison, ComparisonOperator}

/** How one unit test of the answer ended, as its grading recorded it. */
enum TestEnding {
  case Passed

  /** A failed assert that compared two values, as the grading published them. */
  case Mismatch(comparison: AssertionComparison)

  /** The program stopped with `error`, as Python wrote it. */
  case Crashed(error: String)

  /** Failed, with nothing published about why: a hidden test, or an assert that compared no values. */
  case Failed
}

/** A unit test of the answer as the tutor reads it from the test's grading: its name, how it ended and what it checks,
  * in the feedback's language.
  */
final case class PythonTestResult(name: String, ending: TestEnding, description: String) {
  def passed: Boolean = ending == TestEnding.Passed

  /** The texts the run left about this test, the compared values or the error, for the tutor's heuristics. */
  def runTexts: Seq[String] = ending match {
    case TestEnding.Mismatch(comparison) => Seq(comparison.expected, comparison.actual)
    case TestEnding.Crashed(error) => Seq(error)
    case TestEnding.Passed | TestEnding.Failed => Nil
  }

  /** What the run expected and observed, as the tutor tells the LLM: the compared values, with their relation where
    * it is not equality, or the error where none was expected; nothing where the run published neither.
    */
  def expectedAndObserved: Option[(String, String)] = ending match {
    case TestEnding.Mismatch(comparison) =>
      // The LLM reads English; the page words containing from the language map.
      val expected = ExpectedRelation.shown(comparison, (negated, value) => s"${if negated then "does not contain" else "contains"} $value")
      Some(expected -> comparison.actual)
    case TestEnding.Crashed(error) => Some("no error" -> error)
    case TestEnding.Passed | TestEnding.Failed => None
  }
}

/** The relation a failed comparison wanted the actual value to have to the expected one, read from the actual value's
  * side: equality, a Python operator, or containing the expected value, which no operator says from that side.
  */
enum ExpectedRelation {
  case Equal
  case Operator(symbol: String)
  case Contains(negated: Boolean)
}

object ExpectedRelation {
  /** What `comparison` expected, read from the actual value's side: the expected value, after its operator where that
    * is not equality; `contains` words containing it (negated or not), as the page and the LLM word it differently.
    */
  def shown(comparison: AssertionComparison, contains: (Boolean, String) => String): String = of(comparison) match {
    case Equal => comparison.expected
    case Operator(symbol) => s"$symbol ${comparison.expected}"
    case Contains(negated) => contains(negated, comparison.expected)
  }

  def of(comparison: AssertionComparison): ExpectedRelation = {
    val left = comparison.expectedLeft
    comparison.operator match {
      case ComparisonOperator.Eq => Equal
      case ComparisonOperator.NotEq => Operator("!=")
      case ComparisonOperator.Lt => Operator(if left then ">" else "<")
      case ComparisonOperator.LtE => Operator(if left then ">=" else "<=")
      case ComparisonOperator.Gt => Operator(if left then "<" else ">")
      case ComparisonOperator.GtE => Operator(if left then "<=" else ">=")
      case ComparisonOperator.Is => Operator("is")
      case ComparisonOperator.IsNot => Operator("is not")
      case ComparisonOperator.In => if left then Contains(negated = false) else Operator("in")
      case ComparisonOperator.NotIn => if left then Contains(negated = true) else Operator("not in")
    }
  }
}

/** The answer's test results as the tutor reads them from the recorded gradings, and what follows from them as a
  * whole.
  */
final case class PythonRuntimeOutcome(tests: Seq[PythonTestResult]) {

  /** The first error the program stopped with. */
  def runtimeError: Option[String] = tests.iterator.map(_.ending).collectFirst { case TestEnding.Crashed(error) => error }

  /** Whether tests ran and all passed. */
  def allPassed: Boolean = tests.nonEmpty && tests.forall(_.passed)

  /** The share of passed tests, where tests ran. */
  def score: Option[Double] = Option.when(tests.nonEmpty)(tests.count(_.passed).toDouble / tests.size)
}

object PythonRuntimeOutcome:
  val empty: PythonRuntimeOutcome = PythonRuntimeOutcome(Seq.empty)
