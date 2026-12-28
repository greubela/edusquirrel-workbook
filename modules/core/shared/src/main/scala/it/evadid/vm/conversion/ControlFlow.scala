package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}
import it.evadid.vm.conversion.javacode.*
import it.evadid.vm.conversion.layer.{Children, ProgramDeclarations, SourceLines}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.pythoncode.*

import scala.util.control.NonFatal

/** What a statement is in a flowchart. Reading a text yields processes, decisions, loops, functions and classes; the
  * gutter's chart ([[it.evadid.vm.analysis.FlowchartGutter]]) tells returns and console output apart from processes.
  */
enum FlowKind derives upickle.default.ReadWriter {
  case Process, Output, Return, Decision, Loop, Function, Class
}

/** A statement of a Java or Python text as written, placed on its source line `line` (its first row) with its code
  * `text`, at nesting `depth` ([[ProgrammingStateConverter.controlFlow]]): decisions keep both branches (`body`,
  * `otherwise`) and the row of a physical `else`; loops, functions and classes their `body`. A statement with blocks
  * knows its `endLine`, its last line: in Java its closing brace, in Python the last line of its last statement.
  */
final case class FlowStatement(line: Int, text: String, depth: Int, body: List[FlowStatement] = Nil, otherwise: List[FlowStatement] = Nil,
    kind: FlowKind = FlowKind.Process, elseLine: Option[Int] = None, endLine: Option[Int] = None)

/** Reading a text's statements as [[FlowStatement]]s: sequences, decisions, loops and definitions only, each language
  * from its Parsed tree ([[it.evadid.vm.conversion.layer.ParsedReading.controlFlow]]: [[javacode.JavaControlFlow]],
  * [[pythoncode.PythonControlFlow]]). Other control flow (`break`, `try`, `switch`, …) and unreadable code make the text
  * unreadable as such.
  */
private[conversion] object ControlFlow {
  /** A statement a flowchart cannot show: the text is unreadable as one. */
  private[conversion] final class Unsupported extends RuntimeException
}
