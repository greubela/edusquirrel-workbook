package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{SourceLines, SourceSpan}
import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.state.ProgrammingStateTextBased

/** The error a run of the demo's Python stopped with, read from its traceback: a [[Diagnostic]] of kind
  * [[it.evadid.vm.diagnostics.DiagnosticKind.RuntimeError]] at the line of the program that raised it.
  */
object RuntimeErrors {
  private val FramePattern = """^\s+File "([^"]+)", line (\d+)(?:, in .*)?$""".r
  private val ChainSeparators = Set(
    "During handling of the above exception, another exception occurred:",
    "The above exception was the direct cause of the following exception:"
  )

  /** The error of traceback `message` at the statement on the last line of `text` (the program run) its last exception names, with the
    * exception's headline as message; none where no frame of the program lies within `text`.
    */
  def of(message: String, text: String): Option[Diagnostic] = {
    val block = lastException(message)
    val headlineIndex = block.indexWhere(isExceptionHeadline)
    val source = SourceLines(text)
    // The program runs as its module, a file of Python as written named as the module is.
    val module = ProgrammingStateTextBased.readModule(text, Python).module.id
    Option.when(headlineIndex >= 0)(block.take(headlineIndex).collect {
      case FramePattern(file, line) if file == module.name => line.toIntOption.filter(number => number > 0 && number <= source.lineCount)
    }.flatten.lastOption).flatten.map { line =>
      // The line's statement, without its indentation.
      val start = source.offset(line, 1) + source.lineText(line).takeWhile(_.isWhitespace).length
      val span = SourceSpan(start, SourceLines.lineEnd(text, start), line, line)
      Diagnostic.runtimeError(MessageText.Untranslated(block(headlineIndex)), Some(CodeLocation(module, span)))
    }
  }

  /** The headline of the last exception traceback `message` names, such as `ZeroDivisionError: division by zero`;
    * `message` itself where it names none.
    */
  def headline(message: String): String = lastException(message).find(isExceptionHeadline).getOrElse(message.trim)

  /** The lines of the last exception in traceback `message`, after any chained ones. */
  private def lastException(message: String): Vector[String] = {
    val lines = Option(message).getOrElse("").replace("\r\n", "\n").linesIterator.toVector
    lines.drop(lines.lastIndexWhere(ChainSeparators.contains) + 1)
  }

  private def isExceptionHeadline(line: String): Boolean = {
    val name = line.takeWhile(ch => ch.isLetterOrDigit || ch == '_' || ch == '.')
    val suffix = line.drop(name.length)
    name.headOption.exists(SourceNames.nameStart) && (suffix.isEmpty || suffix.startsWith(":"))
  }
}
