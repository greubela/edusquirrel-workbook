package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.Python
import munit.FunSuite

/** Python → BeExpression → Python and BeExpression → Python → BeExpression for every program of [[PythonCorpus]]. */
class PythonRoundTripSpec extends FunSuite {
  PythonCorpus.cases.foreach { example =>
    test(s"python: ${example.name}") {
      val problems = RoundTripChecks.problems(example, Python)
      if problems.nonEmpty then fail(s"${problems.mkString("\n")}\n--- source:\n${example.source}")
    }
  }

  test("the corpus names its programs uniquely") {
    assertEquals(PythonCorpus.cases.map(_.name).diff(PythonCorpus.cases.map(_.name).distinct), Nil)
  }
}
