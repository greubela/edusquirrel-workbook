package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.Java
import munit.FunSuite

/** Java → BeExpression → Java and BeExpression → Java → BeExpression for every program of [[JavaCorpus]]. */
class JavaRoundTripSpec extends FunSuite {
  JavaCorpus.cases.foreach { example =>
    test(s"java: ${example.name}") {
      val problems = RoundTripChecks.problems(example, Java)
      if problems.nonEmpty then fail(s"${problems.mkString("\n")}\n--- source:\n${example.source}")
    }
  }

  test("the corpus names its programs uniquely") {
    assertEquals(JavaCorpus.cases.map(_.name).diff(JavaCorpus.cases.map(_.name).distinct), Nil)
  }
}
