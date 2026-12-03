package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.CodeLexer
import it.evadid.vm.conversion.layer.Phase.Parsed

/** Block headers without a body, as students type them (`def draw():` before writing its body), receive `pass`, so
  * that the text reads as the program meant ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]). They are
  * found on the Parsed tree: a header the grammar cannot read for want of a body is an unparsable line ending in `:`
  * (comments aside, its brackets closed) that no deeper line follows, and a header followed by a blank line reads
  * with an empty block.
  */
private[conversion] object PythonEmptyBodies {
  def filled(source: String): String = {
    val module = PythonFrontend.parse(PythonFrontend.single(source)).toOption.flatMap(_.program.globalCode.headOption)
    // Where each missing body goes: the end of its header line, below that header's indentation.
    val headers = module.toVector.flatMap(_.subtree).flatMap {
      case line: PythonUnparsable[Parsed] @unchecked if header(line.span.text(source)) && !followedByDeeperCode(source, line.span.start, line.span.end) =>
        Some(line.span.end -> indentation(source, line.span.start))
      case block: PythonBlock[Parsed] @unchecked if block.statements.isEmpty =>
        Some(lineEnd(source, block.span.start) -> indentation(source, block.span.start))
      case _ => None
    }.distinct.sortBy(-_._1)
    val newline = if source.contains("\r\n") then "\r\n" else if source.contains("\r") then "\r" else "\n"
    headers.foldLeft(source) { case (text, (at, indent)) => text.take(at) + newline + " " * (indent + 4) + "pass" + text.drop(at) }
  }

  /** Whether `line` ends in a block's `:` (comments aside), outside any bracket or string. */
  private def header(line: String): Boolean = {
    val code = CodeLexer.withoutComments(line, python = true).trim
    code.endsWith(":") && CodeLexer.balanced(code, python = true)
  }

  private def lineStart(source: String, offset: Int): Int =
    (source.lastIndexOf('\n', offset - 1) max source.lastIndexOf('\r', offset - 1)) + 1

  private def lineEnd(source: String, offset: Int): Int =
    Seq(source.indexOf('\n', offset), source.indexOf('\r', offset)).filter(_ >= 0).minOption.getOrElse(source.length)

  /** The spaces and tabs that indent the line `offset` is on. */
  private def indentation(source: String, offset: Int): Int =
    source.drop(lineStart(source, offset)).takeWhile(c => c == ' ' || c == '\t').length

  /** Whether the next line holding code after `end` is indented deeper than the line of `start`. */
  private def followedByDeeperCode(source: String, start: Int, end: Int): Boolean =
    source.drop(lineEnd(source, end)).linesIterator.find(line => line.trim.nonEmpty && !line.trim.startsWith("#"))
      .exists(line => line.takeWhile(c => c == ' ' || c == '\t').length > indentation(source, start))
}
