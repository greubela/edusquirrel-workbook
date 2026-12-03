package it.evadid.vm.conversion

import it.evadid.vm.conversion.javacode.MoveMainMethodsToGlobalCode
import it.evadid.vm.conversion.layer.{CodeLexer, ParsedAstElement, ProgramDeclarations, UnparsableAstElement}
import it.evadid.vm.parsing.source.SourceSpan

/** A Java or Python text as written, as editors read it ([[ProgrammingStateConverter.source]]): the Parsed layer of the
  * text as a program's only module (the frontend's parse step), its declarations and what the grammar cannot read; the
  * lexer ([[CodeLexer]]) tells whether brackets, strings and comments close. Views are kept per text
  * ([[SourceSteps.javaSourceView]]); no syntax tree is exposed.
  */
final class SourceView private[conversion] (parsed: ParsedProgram) {
  private val python = parsed.isInstanceOf[ParsedProgram.Python]
  private val (text, root): (String, ParsedAstElement) = parsed match {
    case ParsedProgram.Java(read) => read.texts.values.head -> read.program.classDefinitions.head
    case ParsedProgram.Python(read) => read.texts.values.head -> read.program.globalCode.head
  }

  /** The classes, functions and attributes the text declares as written. */
  lazy val declarations: ProgramDeclarations = parsed match {
    case ParsedProgram.Java(read) => SourceSteps.javaDeclarations(read).orThrow.declarations
    case ParsedProgram.Python(read) => SourceSteps.pythonDeclarations(read).orThrow.declarations
  }

  /** Where the grammar cannot read the text, in source order. */
  lazy val unreadable: Vector[SourceSpan] = root.subtree.collect { case node: UnparsableAstElement => node.span }.toVector

  /** The Java classes holding a program start (`static void main(String[] args)`), in source order; the first one runs. */
  lazy val entryClasses: Vector[String] = parsed match {
    case ParsedProgram.Java(read) => MoveMainMethodsToGlobalCode(read.texts).entryClasses(read.program).map(_.name)
    case ParsedProgram.Python(_) => Vector.empty
  }

  /** Whether every bracket, string and comment is closed. */
  lazy val balanced: Boolean = CodeLexer.balanced(text, python)

  /** Whether `[start, end)` holds only whitespace and closed comments besides the disjoint `spans` within it. */
  def onlyTriviaAround(start: Int, end: Int, spans: Seq[SourceSpan]): Boolean =
    (start +: spans.sortBy(_.start).flatMap(span => Seq(span.start, span.end)) :+ end).grouped(2).forall {
      case Seq(from, to) => from >= to || CodeLexer.trivia(text.substring(from, to), python)
      case _ => true
    }
}
