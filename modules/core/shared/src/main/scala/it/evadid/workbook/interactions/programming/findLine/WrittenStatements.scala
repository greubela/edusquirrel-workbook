package it.evadid.workbook.interactions.programming.findLine

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.SourceSpan
import it.evadid.vm.modules.ModuleCommand
import it.evadid.vm.execution.{ProgramEngine, ProgramLogEntry, ProgramLogEvent, ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.vm.state.snap.SnapBlockMarks
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.ExecutionContextInformation

import scala.concurrent.Future

/** A program as written in one language, as the code view shows it: the one place mapping a pointer to a statement
  * and, with a run of what is shown ([[state]]), a drawn line to its statement, for the view and for [[FindLineGrader]]
  * alike. A statement's place is the line it starts on in a text and its block's number in Snap ([[SnapBlockMarks]]); a
  * run logs the place of the call that issued each command ([[ProgramLogEntry.Module]]'s site).
  */
sealed trait WrittenStatements {
  def language: ProgrammingLanguage

  /** The program as shown, whose run names the places of its calls: the text, or the project with marked blocks. */
  def state: ProgrammingState
}

object WrittenStatements {
  /** One module of Java or Python (`text`) with its statements: the parts reading records a source span for
    * ([[it.evadid.vm.conversion.ReadProgram.sourceOrigins]]).
    */
  final case class Source(written: ProgrammingStateTextBased, statements: Vector[SourceSpan]) extends WrittenStatements {
    def language: ProgrammingLanguage = written.associatedLanguage

    def text: String = written.toString

    def state: ProgrammingState = written

    /** The innermost statement covering `line` (1-based): the one a click on that line chooses. */
    def statementOn(line: Int): Option[SourceSpan] =
      statements.filter(span => span.startLine <= line && line <= span.endLine).minByOption(span => span.end - span.start)
  }

  /** A Snap project whose `blocks` command blocks carry their numbers ([[SnapBlockMarks.marked]]). */
  final case class Blocks(project: ProgrammingStateSnapStructured, blocks: Int) extends WrittenStatements {
    def language: ProgrammingLanguage = SnapLanguage

    def state: ProgrammingState = project
  }

  /** `program` written in `language`: as one Java or Python module, or as a Snap project; why not where it cannot be. */
  def of(program: ProgrammingState, language: ProgrammingLanguage): Either[String, WrittenStatements] = for {
    converted <- ProgrammingStateConverter.convertToLanguage(program, language).toOption
      .toRight(s"The program cannot be written in ${language.name}.")
    written <- converted match {
      case snap: ProgrammingStateSnapStructured =>
        val (document, count) = SnapBlockMarks.marked(snap.model)
        Right(Blocks(ProgrammingStateSnapStructured(document, snap.metaInformation), count))
      case text: ProgrammingStateTextBased if text.modules.size == 1 => ProgrammingStateConverter.read(text).toOption
        .toRight(s"The ${text.associatedLanguage.name} program cannot be read.")
        .map(read => Source(text, read.sourceOrigins.values.toVector.map(_.span).distinct.sortBy(span => (span.start, -span.end))))
      case _ => Left(s"The program is no single ${language.name} module.")
    }
  } yield written

  /** The run that names where `written`'s calls are: static, as only the interpreter knows the places of every
    * language's calls (Pyodide only those of Python as written).
    */
  val run: ProgramRunRequest = ProgramRunRequest(engine = ProgramEngine.Static)

  /** The places of the statements that drew the lines of `written`, in drawing order ([[TurtleGraphic.renderLines]]),
    * from its [[run]].
    */
  def drawnBy(written: WrittenStatements, execution: ExecutionContextInformation): Future[Vector[Option[Int]]] =
    execution.programs.run(written.state, run).map(drawnBy)(using execution.futureExecutionContext)

  /** The places of the calls that drew `record`'s lines, in drawing order. */
  def drawnBy(record: ProgramRunRecord): Vector[Option[Int]] = {
    val drawn = record.log.entries.collect { case ProgramLogEvent(_, ProgramLogEntry.Module(ModuleCommand.Turtle(command), site)) => command -> site.map(_.line) }
    TurtleGraphic.lineCommands(drawn.map(_._1)).map(command => drawn.lift(command).flatMap(_._2))
  }
}
