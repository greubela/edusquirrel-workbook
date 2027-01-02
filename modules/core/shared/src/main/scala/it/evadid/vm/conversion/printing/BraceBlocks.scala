package it.evadid.vm.conversion.printing

import it.evadid.core.util.text.CodeStringBuilderMutable
import it.evadid.vm.conversion.layer.LayoutStyle

/** Blocks in braces as the writers of Java, Scala and Arduino C lay them out. */
private[conversion] object BraceBlocks {
  /** A header up to its opening brace, the indented body and the closing brace. */
  def block(header: String, text: String): String = s"$header${body(text)}\n}"

  /** An `if` with its branches, each with its condition but for the last `else`: `if (a) { … } else if (b) { … } else { … }`. */
  def branches(written: Seq[(Option[String], String)]): String = written.map((condition, text) =>
    s"${condition.fold("")(condition => s"if ($condition) ")}{${body(text)}\n}").mkString(" else ")

  /** The lines of a block body after its opening brace, each indented; a line continuing a multi-line literal keeps
    * its text, an empty body has no line.
    */
  private def body(text: String): String = {
    val lines = text.split("\n").toIndexedSeq
    val continued = CodeStringBuilderMutable.continuesLiteral(lines)
    if text.isEmpty then ""
    else lines.indices.map(index => "\n" + (if continued(index) || lines(index).isEmpty then lines(index) else " " * LayoutStyle.indentUnit + lines(index))).mkString
  }
}
