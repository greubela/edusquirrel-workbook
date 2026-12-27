package it.evadid.homepage.ultrichdemo.ui

import it.evadid.vm.diagnostics.Severity
import it.evadid.vm.execution.python.PythonRuntime
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor

object PythonCodeMirrorDiagnostics:

  private val FramePattern = """^\s+File "([^"]+)", line (\d+)(?:, in .*)?$""".r
  private val ChainSeparators = Set(
    "During handling of the above exception, another exception occurred:",
    "The above exception was the direct cause of the following exception:"
  )

  def forRuntimeMessage(message: String): Option[CodeMirrorEditor.Diagnostic] =
    val lines = Option(message).getOrElse("").replace("\r\n", "\n").linesIterator.toVector
    val block = lines.drop(lines.lastIndexWhere(ChainSeparators.contains) + 1)
    val headlineIndex = block.indexWhere(isExceptionHeadline)
    if headlineIndex < 0 then None
    else
      block.take(headlineIndex).collect {
        case FramePattern(PythonRuntime.programFile, line) => line.toIntOption.filter(_ > 0)
      }.flatten.lastOption.map { lineNr =>
        CodeMirrorEditor.Diagnostic(line = lineNr, message = block(headlineIndex), severity = Severity.Error)
      }

  def deduplicate(diagnostics: Seq[CodeMirrorEditor.Diagnostic]): Seq[CodeMirrorEditor.Diagnostic] =
    diagnostics.distinctBy(d => (d.line, d.endLine, d.fromCh, d.toCh, d.message))

  private def isExceptionHeadline(line: String): Boolean =
    val name = line.takeWhile(ch => ch.isLetterOrDigit || ch == '_' || ch == '.')
    val suffix = line.drop(name.length)
    name.headOption.exists(ch => ch.isLetter || ch == '_') &&
      (suffix.isEmpty || suffix.startsWith(":"))
