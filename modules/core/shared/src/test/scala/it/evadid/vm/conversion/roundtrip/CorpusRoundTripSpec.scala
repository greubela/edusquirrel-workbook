package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, Scala}
import munit.FunSuite

/** Every program of [[JavaCorpus]], [[PythonCorpus]] and [[ScalaCorpus]], read once: source → BeExpression → source → BeExpression in
  * its own language and, when supported, through the other languages ([[RoundTripChecks.problems]]).
  */
class CorpusRoundTripSpec extends FunSuite {
  for (corpus, language, others) <- Seq((JavaCorpus.cases, Java, Seq(Python, Scala)), (PythonCorpus.cases, Python, Seq(Java, Scala)),
    (ScalaCorpus.cases, Scala, Seq(Java, Python))) do {
    val prefix = language.toString.toLowerCase
    corpus.foreach { example =>
      test(s"$prefix: ${example.name}") {
        val problems = RoundTripChecks.problems(example, language, others)
        if problems.nonEmpty then fail(s"${problems.mkString("\n")}\n--- source:\n${example.source}")
      }
    }
    test(s"the $prefix corpus names its programs uniquely") {
      assertEquals(corpus.map(_.name).diff(corpus.map(_.name).distinct), Nil)
    }
  }
}
