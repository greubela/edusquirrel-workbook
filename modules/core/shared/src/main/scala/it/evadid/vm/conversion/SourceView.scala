package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.ProgramDeclarations
import it.evadid.vm.parsing.source.{JavaSource, PythonSource, SourceSpan}

/** A Java or Python text as written, as editors read it ([[ProgrammingStateConverter.source]]): its declarations, what
  * the grammar cannot read and whether it is closed. The text is read once by the reading pipeline and kept
  * ([[it.evadid.vm.parsing.source.SourceParsing]]); no syntax tree is exposed.
  */
final class SourceView private[conversion] (read: JavaSource | PythonSource) {
  /** The classes, functions and attributes the text declares as written. */
  def declarations: ProgramDeclarations = read match {
    case java: JavaSource => java.declarations
    case python: PythonSource => python.declarations
  }

  /** Where the grammar cannot read the text, in source order. */
  def unreadable: Vector[SourceSpan] = read match {
    case java: JavaSource => java.unreadable.map(_.span)
    case python: PythonSource => python.unreadable.map(_.span)
  }

  /** The Java classes holding a program start (`static void main(String[] args)`), in source order; the first one runs. */
  def entryClasses: Vector[String] = read match {
    case java: JavaSource => java.entryClasses
    case _: PythonSource => Vector.empty
  }

  /** Whether every bracket, string and comment is closed. */
  def balanced: Boolean = read match {
    case java: JavaSource => java.balanced
    case python: PythonSource => python.balanced
  }

  /** Whether `[start, end)` holds only whitespace and comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean = read match {
    case java: JavaSource => java.onlyTriviaAround(start, end, spans)
    case python: PythonSource => python.onlyTriviaAround(start, end, spans)
  }
}
