package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.roundtrip.RoundTripCase.Expected
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

import scala.util.Try

/** Every supported program of both corpora through the other language: Python → BeExpression → Java → BeExpression and
  * Java → BeExpression → Python → BeExpression. Nothing is lost, the program behaves alike, the other language's text
  * reads back to a program that prints that text again, and the program prints the same text in its own language as
  * before the trip.
  */
class CrossLanguageCorpusSpec extends FunSuite {
  private def problems(example: RoundTripCase, origin: ProgrammingLanguage, other: ProgrammingLanguage): Seq[String] = {
    val found = Vector.newBuilder[String]
    def check(ok: => Boolean, message: => String): Unit =
      if !Try(ok).getOrElse(false) then found += message
    val first = ProgrammingState.fromRaw(example.source, origin)
    val conversion = Try(RoundTripChecks.printed(first.toBeExpression, other))
    if conversion.isFailure then found += s"converting to $other fails: ${conversion.failed.get.getMessage}"
    else {
      val converted = conversion.get
      val otherText = converted.toString
      // The text read again as an editor keeps it: with the converted state's meta information.
      def reread: ProgrammingState = converted match {
        case java: ProgrammingStateJavaStructured => java.withSource(otherText)
        case python: ProgrammingStatePythonStructured =>
          ProgrammingStatePythonStructured.fromRaw(otherText).copy(metaInformation = python.metaInformation)
        case other => throw IllegalStateException(s"No text state: $other")
      }
      Try(reread.toBeExpression).fold(error => found += s"reading the $other text fails: $error", second => {
        val expectedOrigin = if origin == Python then example.normalizedThroughJava.fold(first)(ProgrammingState.fromRaw(_, origin)) else first
        val ownBefore = RoundTripChecks.printed(expectedOrigin.toBeExpression, origin).toString
        val ownAfter = RoundTripChecks.printed(second, origin).toString
        check(RoundTripChecks.behaviour(second) == RoundTripChecks.behaviour(first.toBeExpression),
          s"behaviour changes: ${RoundTripChecks.behaviour(first.toBeExpression)} became ${RoundTripChecks.behaviour(second)}\n--- $other:\n$otherText")
        check(RoundTripChecks.printed(second, other).toString == otherText,
          s"the $other text is not stable:\n${RoundTripChecks.diff(otherText, RoundTripChecks.printed(second, other).toString)}\n--- $other:\n$otherText")
        check(RoundTripChecks.normalized(ownAfter, origin) == RoundTripChecks.normalized(ownBefore, origin), s"the $origin text changes through $other:\n${RoundTripChecks.diff(ownBefore, ownAfter)}\n--- before:\n$ownBefore\n--- $other:\n$otherText")
      })
    }
    found.result()
  }

  for (corpus, origin, other) <- Seq((PythonCorpus.cases, Python, Java), (JavaCorpus.cases, Java, Python));
      example <- corpus if example.expected == Expected.Supported do {
    test(s"${origin.toString.toLowerCase} via ${other.toString.toLowerCase}: ${example.name}") {
      val found = problems(example, origin, other)
      if found.nonEmpty then fail(s"${found.mkString("\n")}\n--- source:\n${example.source}")
    }
  }
}
