package it.evadid.vm.conversion.roundtrip

import it.evadid.core.datastructures.language.AppLanguage.{English, Java, ProgrammingLanguage, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.roundtrip.RoundTripCase.Expected
import it.evadid.workbook.interactions.programming.state.*

import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.views.LayoutFreeProgram

import scala.util.{Failure, Success, Try}

/** The round trips of one language: source → BeExpression → source → BeExpression.
  *
  * Reading a program (E1) and printing it (P2) normalizes it once; from there both are fixpoints: P2 read and printed
  * again is P2, and its expression (E2) printed and read again is E2, node for node. E1 and E2 behave alike. Parts
  * without a shared form stay in the program as written, through every step.
  */
object RoundTripChecks {
  def text(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): String = language match {
    // These state constructors use the writing routes, and compose their modules for export (imports before classes).
    case Python => ProgrammingStatePythonStructured.of(program, English).toString
    case Java => ProgrammingStateJavaStructured.of(program, English).toString
    case other => throw IllegalArgumentException(s"No round trip for $other")
  }

  /** The program's text read as raw text, with the meta information the written state records for what its language
    * cannot show (Python: package-private members, a class's visibility), as an editor keeps a state's meta information.
    */
  def printed(program: ProgrammingStateBeExpression, language: ProgrammingLanguage): ProgrammingState = language match {
    case Python =>
      val written = ProgrammingStatePythonStructured.of(program, English)
      val read = ProgrammingStatePythonStructured.fromRaw(written.toString, program.availableDependencies)
      read.copy(metaInformation = read.metaInformation.copy(visibilities = written.metaInformation.visibilities))
    case _ => ProgrammingState.fromRaw(text(program, language), language, program.availableDependencies)
  }

  def normalized(source: String, language: ProgrammingLanguage): LayoutFreeProgram = {
    val route = if language == Java then ControllerPipelines.java.comparable else ControllerPipelines.python.comparable
    ControllerPipelines.outcome(route(if language == Java then it.evadid.vm.pipeline.javacode.JavaFrontend.single(source) else it.evadid.vm.pipeline.pythoncode.PythonFrontend.single(source))).fold(throw _, identity)
  }

  def unsupportedParts(expression: BeExpression): Seq[String] =
    expression.subtree.collect { case part: BeExpressionUnsupported => part.originalSource }.toSeq
  def unparsableParts(expression: BeExpression): Seq[String] =
    expression.subtree.collect { case part: BeExpressionUnparsable => part.originalSource }.toSeq

  /** What a run shows: output, errors, drawing and how it ended. */
  def behaviour(program: ProgrammingStateBeExpression): String = {
    val run = program.programExecution
    s"stdout=${run.stdout}|stderr=${run.stderr}|turtle=${run.moduleCommands(it.evadid.vm.modules.BeModules.Turtle)}|status=${run.status}"
  }

  def diff(expected: String, obtained: String): String = {
    val (left, right) = (expected.linesIterator.toVector, obtained.linesIterator.toVector)
    left.zipAll(right, "<none>", "<none>").zipWithIndex.filter { case ((l, r), _) => l != r }.take(4)
      .map { case ((l, r), index) => s"    line ${index + 1}: [$l] became [$r]" }.mkString("\n")
  }

  /** Everything wrong with `example` in `language`; empty when it reads as expected and round-trips. */
  def problems(example: RoundTripCase, language: ProgrammingLanguage): Seq[String] = {
    val found = Vector.newBuilder[String]
    def check(ok: => Boolean, message: => String): Unit =
      Try(ok) match {
        case Success(true) => ()
        case Success(false) => found += message
        case Failure(error) => found += s"$message: ${error.getClass.getSimpleName} ${Option(error.getMessage).getOrElse("")}"
      }
    Try(ProgrammingState.fromRaw(example.source, language).toBeExpression) match {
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
        Try {
          val second = printed(first, language)
          val secondText = second.toString
          val secondExpression = second.toBeExpression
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
    }
    found.result()
  }
}
