package it.evadid.vm.conversion.layer

/** How a language's code is laid out, in spaces and lines: what its writer writes, what formatting produces
  * ([[SourceLayout]]) and what static feedback recommends. `continuation` indents a line that continues a statement,
  * `maxBlankLines` caps a run of blank lines, `inlineCommentGap` separates a comment from the code before it.
  */
final case class LayoutStyle(indent: Int, continuation: Int, maxBlankLines: Int, inlineCommentGap: Int)

object LayoutStyle {
  /** One level of indentation, in every language. */
  val indentUnit: Int = 4

  val java: LayoutStyle = LayoutStyle(indentUnit, continuation = 2 * indentUnit, maxBlankLines = 1, inlineCommentGap = 1)

  /** PEP 8: hanging indents of one level, at most two blank lines, two spaces before an inline comment. */
  val python: LayoutStyle = LayoutStyle(indentUnit, continuation = indentUnit, maxBlankLines = 2, inlineCommentGap = 2)
}
