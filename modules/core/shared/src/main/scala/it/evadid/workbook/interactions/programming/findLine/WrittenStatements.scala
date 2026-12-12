package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{SourceIdentity, SourceSpan}
import it.evadid.vm.modules.BeModules
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGraphic
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateTextBased}

/** A program as written in one text language (its one module's `text`, as the code view shows it) with its statements:
  * the parts reading records a source span for ([[it.evadid.vm.conversion.ReadProgram.sourceOrigins]]), and for each
  * line the program draws ([[TurtleGraphic.renderLines]]) the statement whose call drew it, run from the tree read from
  * this text ([[it.evadid.vm.simulation.ProgramExecution.turtleCalls]]). It is the one place mapping a pointer to a
  * statement and a drawn line to its statement, for the view and for [[FindLineGrader]] alike. A statement is named by
  * the line it starts on.
  */
final case class WrittenStatements(language: ProgrammingLanguage, text: String, statements: Vector[SourceSpan],
    drawnBy: Vector[Option[SourceSpan]]) {

  /** The innermost statement covering `line` (1-based): the one a click on that line chooses. */
  def statementOn(line: Int): Option[SourceSpan] =
    statements.filter(span => span.startLine <= line && line <= span.endLine).minByOption(span => span.end - span.start)

  /** The statement starting on `line`, as a [[ChosenStatement]] names it. */
  def startingOn(line: Int): Option[SourceSpan] = statementOn(line).filter(_.startLine == line)

  /** The statement whose call drew the program's line `index` (0-based, in drawing order). */
  def drawing(index: Int): Option[SourceSpan] = drawnBy.lift(index).flatten
}

object WrittenStatements {
  /** `program` written in `language`, a text language, as one module; why not where it cannot be. */
  def of(program: ProgrammingState, language: ProgrammingLanguage): Either[String, WrittenStatements] = for {
    converted <- ProgrammingStateConverter.convertToLanguage(program, language).toOption
      .toRight(s"The program cannot be written in ${language.name}.")
    written <- Some(converted).collect { case text: ProgrammingStateTextBased if text.modules.size == 1 => text }
      .toRight(s"The program is no single ${language.name} module.")
    read <- ProgrammingStateConverter.read(written).toOption.toRight(s"The ${language.name} program cannot be read.")
  } yield {
    val execution = read.program.programExecution
    val drawnLines = TurtleGraphic.lineCommands(execution.moduleCommands(BeModules.Turtle))
    def origin(call: BeExpression) = read.sourceOrigins.get(SourceIdentity(call))
    WrittenStatements(language, written.toString, read.sourceOrigins.values.toVector.distinct.sortBy(span => (span.start, -span.end)),
      drawnLines.map(command => execution.turtleCalls.lift(command).flatMap(origin)))
  }
}
