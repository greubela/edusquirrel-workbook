package it.evadid.vm.conversion.roundtrip

import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.roundtrip.RoundTripCase.Expected
import it.evadid.vm.state.*

import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.views.LayoutFreeProgram

import scala.util.{Failure, Success, Try}
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.modules.BeModules

/** The round trips of one language, source → BeExpression → source → BeExpression, and through the other one.
  *
  * Reading a program (E1) and printing it (P2) normalizes it once; from there both are fixpoints: P2 read and printed
  * again is P2, and its expression (E2) printed and read again is E2, node for node. E1 and E2 behave alike. Parts
  * without a shared form stay in the program as written, through every step.
  */
object RoundTripChecks {
  def text(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): String = language match {
    // These state constructors use the writing routes, and compose their modules for export (imports before classes).
    case Python => ProgrammingStateTextBased.of(program, Python, English).toString
    case Java => ProgrammingStateTextBased.of(program, Java, English).toString
    case other => throw IllegalArgumentException(s"No round trip for $other")
  }

  /** The program's text read as raw text, as an editor reads it. */
  def printed(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): ProgrammingState =
    ProgrammingState.fromRaw(text(program, language), language, program.availableDependencies)

  /** `program` as `language`'s writer changes it before writing ([[it.evadid.vm.conversion.writing.WritingPattern]]). */
  def throughPatterns(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): ProgrammingStateBeExpression =
    LanguageProfile.of(language).flatMap(_.writer).get.prepared(English)(program).orThrow

  def normalized(source: String, language: ProgrammingLanguage): LayoutFreeProgram = {
    val reading = Pipelines.textReading(language).getOrElse(throw IllegalArgumentException(s"$language has no text reading"))
    reading.comparable(reading.frontend.single(source)).toEither.fold(throw _, identity)
  }

  def unsupportedParts(expression: BeExpression): Seq[String] =
    expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource }.toSeq

  def unparsableParts(expression: BeExpression): Seq[String] =
    expression.subtree.collect { case part: BeExpressionUnparsable => part.originalSource }.toSeq

  /** What a run shows: output, errors, drawing and how it ended. */
  def behaviour(program: ProgrammingStateBeExpression): String = {
    val run = program.startupRun
    s"stdout=${run.stdout}|stderr=${run.stderr}|turtle=${run.moduleCommands(BeModules.Turtle)}|status=${run.status}"
  }

  def diff(expected: String, obtained: String): String = {
    val (left, right) = (expected.linesIterator.toVector, obtained.linesIterator.toVector)
    left.zipAll(right, "<none>", "<none>").zipWithIndex.filter { case ((l, r), _) => l != r }.take(4)
      .map { case ((l, r), index) => s"    line ${index + 1}: [$l] became [$r]" }.mkString("\n")
  }

  /** Everything wrong with `example` read in `language`; empty when it reads as expected, round-trips in its own
    * language and, when supported, through `other` ([[crossProblems]]). Reading, printing and running happen once for
    * both checks.
    */
  def problems(example: RoundTripCase, language: ProgrammingLanguage, other: ProgrammingLanguage): Seq[String] = {
    val found = Vector.newBuilder[String]

    def check(ok: => Boolean, message: => String): Unit =
      Try(ok) match {
        case Success(true) => ()
        case Success(false) => found += message
        case Failure(error) => found += s"$message: ${error.getClass.getSimpleName} ${Option(error.getMessage).getOrElse("")}"
      }

    Try(ProgrammingState.fromRaw(example.source, language, KnownDependencies.libraries).toBeExpression) match {
      case Failure(error) => found += s"reading fails: ${error.getMessage}"
      case Success(first) =>
        val unsupported = unsupportedParts(first.expression)
        val unparsable = unparsableParts(first.expression)
        example.expected match {
          case Expected.Supported =>
            check(unsupported.isEmpty && unparsable.isEmpty, s"reads with placeholders: unsupported $unsupported, unparsable $unparsable")
            check(first.unknownDependency.isEmpty, s"reads with unknown dependencies: ${first.unknownDependency}")
          case Expected.Unsupported(fragments) =>
            check(unparsable.isEmpty, s"reads as unparsable: $unparsable")
            fragments.foreach(fragment => check(unsupported.exists(_.contains(fragment)), s"'$fragment' is not unsupported; unsupported: $unsupported"))
          case Expected.Unparsable(fragments) =>
            fragments.foreach(fragment => check(unparsable.exists(_.contains(fragment)), s"'$fragment' is not unparsable; unparsable: $unparsable, unsupported $unsupported"))
        }
        val second = Try(printed(first, language))
        Try {
          val secondText = second.get.toString
          val secondExpression = second.get.toBeExpression
          val third = printed(secondExpression, language)
          check(third.toString == secondText, s"printed source is not stable:\n${diff(secondText, third.toString)}\n--- printed once:\n$secondText")
          check(normalized(third.toString, language) == normalized(secondText, language), s"expression read from the printed source is not stable:\n$secondText")
          example.expected match {
            case Expected.Supported =>
              check(behaviour(first) == behaviour(secondExpression),
                s"behaviour changes: ${behaviour(first)} became ${behaviour(secondExpression)}\n$secondText")
            case Expected.Unsupported(fragments) =>
              fragments.foreach(fragment => check(secondText.contains(fragment), s"'$fragment' is lost in the printed source:\n$secondText"))
              check(unsupportedParts(secondExpression.expression).sorted == unsupported.sorted,
                s"unsupported parts change: $unsupported became ${unsupportedParts(secondExpression.expression)}")
            case Expected.Unparsable(fragments) =>
              fragments.foreach(fragment => check(secondText.contains(fragment), s"'$fragment' is lost in the printed source:\n$secondText"))
          }
        }.failed.foreach(error => found += s"round trip fails: ${error.getClass.getSimpleName} ${error.getMessage}")
        if example.expected == Expected.Supported then {
          // The program's own text before the trip: printed once with what the other language's writing patterns change
          // (Python's overloads and visibilities, which stay changed), or printed from its form through Java where given.
          val ownBefore = Try(example.normalizedThroughJava.filter(_ => language == Python)
            .fold(printed(throughPatterns(first, other), language))(source =>
              printed(ProgrammingState.fromRaw(source, language, KnownDependencies.libraries).toBeExpression, language)).toString)
          found ++= crossProblems(first, language, other, ownBefore)
        }
    }
    found.result()
  }

  /** The supported program `first`, read in `origin`, through `other`: origin → BeExpression → other → BeExpression.
    * Nothing is lost, the program behaves alike, the other language's text reads back to a program that prints that
    * text again, and the program prints its own text from before the trip (`ownBefore`) again.
    */
  private def crossProblems(first: ProgrammingStateBeExpression, origin: ProgrammingLanguage, other: ProgrammingLanguage,
      ownBefore: Try[String]): Seq[String] = {
    val found = Vector.newBuilder[String]

    def check(ok: => Boolean, message: => String): Unit =
      if !Try(ok).getOrElse(false) then found += message

    Try(printed(first, other)) match {
      case Failure(error) => found += s"converting to $other fails: ${error.getMessage}"
      case Success(converted) =>
        val otherText = converted.toString

        // The text read again as an editor reads it.
        def reread: ProgrammingState = converted match {
          case text: ProgrammingStateTextBased => ProgrammingStateTextBased.fromRaw(otherText, text.associatedLanguage, text.availableDependencies)
          case state => throw IllegalStateException(s"No text state: $state")
        }

        Try(reread.toBeExpression).fold(error => found += s"reading the $other text fails: $error", second => {
          check(behaviour(second) == behaviour(first),
            s"behaviour changes through $other: ${behaviour(first)} became ${behaviour(second)}\n--- $other:\n$otherText")
          lazy val otherAgain = printed(second, other).toString
          check(otherAgain == otherText, s"the $other text is not stable:\n${diff(otherText, otherAgain)}\n--- $other:\n$otherText")
          lazy val ownAfter = printed(second, origin).toString
          check(normalized(ownAfter, origin) == normalized(ownBefore.get, origin),
            s"the $origin text changes through $other:\n${diff(ownBefore.getOrElse(""), Try(ownAfter).getOrElse(""))}\n--- before:\n${ownBefore.getOrElse("")}\n--- $other:\n$otherText")
        })
    }
    found.result()
  }
}
