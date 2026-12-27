package it.evadid.workbook.interactions.programming.findLine

import it.evadid.vm.state.snap.SnapBlockMarks
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.execution.ProgramExecution
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, ProgrammingStateTextBased}

/** A program as written in one language, as the code view shows it, with the place of the statement that drew each line
  * the program draws ([[TurtleGraphic.renderLines]]): the innermost statement around the call that issued its command,
  * run from the tree read from what is shown ([[it.evadid.vm.execution.ProgramExecution.origins]]). It is the one
  * place mapping a pointer to a statement and a drawn line to its statement, for the view and for [[FindLineGrader]]
  * alike. A statement's place is the line it starts on in a text and its block's number in Snap ([[SnapBlockMarks]]).
  */
sealed trait WrittenStatements {
  def language: ProgrammingLanguage

  /** The places of the statements that drew the program's lines, in drawing order. */
  def drawnBy: Vector[Option[Int]]

  /** The place of the statement that drew the program's line `index` (0-based, in drawing order). */
  final def drawing(index: Int): Option[Int] = drawnBy.lift(index).flatten
}

object WrittenStatements {
  /** One module of Java or Python (`text`) with its statements: the parts reading records a source span for
    * ([[it.evadid.vm.conversion.ReadProgram.sourceOrigins]]).
    */
  final case class Source(language: ProgrammingLanguage, text: String, statements: Vector[SourceSpan], drawnBy: Vector[Option[Int]])
    extends WrittenStatements {
    /** The innermost statement covering `line` (1-based): the one a click on that line chooses. */
    def statementOn(line: Int): Option[SourceSpan] =
      statements.filter(span => span.startLine <= line && line <= span.endLine).minByOption(span => span.end - span.start)
  }

  /** A Snap project whose `blocks` command blocks carry their numbers ([[SnapBlockMarks.marked]]). */
  final case class Blocks(project: ProgrammingStateSnapStructured, blocks: Int, drawnBy: Vector[Option[Int]]) extends WrittenStatements {
    def language: ProgrammingLanguage = SnapLanguage
  }

  /** `program` written in `language`: as one Java or Python module, or as a Snap project; why not where it cannot be. */
  def of(program: ProgrammingState, language: ProgrammingLanguage): Either[String, WrittenStatements] = for {
    converted <- ProgrammingStateConverter.convertToLanguage(program, language).toOption
      .toRight(s"The program cannot be written in ${language.name}.")
    written <- converted match {
      case snap: ProgrammingStateSnapStructured => blocks(snap)
      case text: ProgrammingStateTextBased if text.modules.size == 1 => source(text)
      case _ => Left(s"The program is no single ${language.name} module.")
    }
  } yield written

  private def source(written: ProgrammingStateTextBased): Either[String, Source] =
    ProgrammingStateConverter.read(written).toOption.toRight(s"The ${written.associatedLanguage.name} program cannot be read.").map { read =>
      def origin(call: BeExpression) = read.sourceOrigins.get(SourceIdentity(call)).map(_.span.startLine)

      Source(written.associatedLanguage, written.toString, read.sourceOrigins.values.toVector.map(_.span).distinct.sortBy(span => (span.start, -span.end)),
        drawnBy(read.program.programExecution, origin))
    }

  private def blocks(snap: ProgrammingStateSnapStructured): Either[String, Blocks] = {
    val (document, count) = SnapBlockMarks.marked(snap.model)
    ProgrammingStateConverter.readSnap(document, snap.metaInformation).toOption.toRight("The Snap project cannot be read.").map { read =>
      val numbers = SnapBlockMarks.numbered(read.expression)
      Blocks(ProgrammingStateSnapStructured(document, snap.metaInformation), count,
        drawnBy(read.programExecution, call => numbers.get(SourceIdentity(call))))
    }
  }

  /** For each line `execution` draws, the place `placeOf` gives the call that issued its command. */
  private def drawnBy(execution: ProgramExecution, placeOf: BeExpression => Option[Int]): Vector[Option[Int]] = {
    val drawn = execution.recorded.zip(execution.origins).collect { case (ModuleCommand.Turtle(command), origin) => command -> origin }
    TurtleGraphic.lineCommands(drawn.map(_._1)).map(command => drawn.lift(command).flatMap((_, origin) => placeOf(origin)))
  }
}
