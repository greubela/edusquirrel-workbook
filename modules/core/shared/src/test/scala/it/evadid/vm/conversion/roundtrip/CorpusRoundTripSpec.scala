package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import munit.FunSuite

/** Every program of [[JavaCorpus]] and [[PythonCorpus]], read once: source → BeExpression → source → BeExpression in
  * its own language and, when supported, through the other language ([[RoundTripChecks.problems]]).
  */
class CorpusRoundTripSpec extends FunSuite {
  for (corpus, language, other) <- Seq((JavaCorpus.cases, Java, Python), (PythonCorpus.cases, Python, Java)) do {
    val prefix = language.toString.toLowerCase
    corpus.foreach { example =>
      test(s"$prefix: ${example.name}") {
        val problems = RoundTripChecks.problems(example, language, other)
        if problems.nonEmpty then fail(s"${problems.mkString("\n")}\n--- source:\n${example.source}")
      }
    }
    test(s"the $prefix corpus names its programs uniquely") {
      assertEquals(corpus.map(_.name).diff(corpus.map(_.name).distinct), Nil)
    }
  }
}
