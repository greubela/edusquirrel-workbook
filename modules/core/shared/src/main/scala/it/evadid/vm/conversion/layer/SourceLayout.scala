package it.evadid.vm.conversion.layer

import scala.collection.Searching.*

/** What formatting shares between languages (`JavaLayout`, `PythonLayout`): a text's tokens, the whitespace between
  * them (the gaps) and the text laid out again. Formatting changes only gaps, so a text keeps its tokens, comments
  * included ([[sameTokens]]); a block comment's later lines move with its first.
  */
private[conversion] object SourceLayout {
  /** The tokens of `source` (one language's scan). Gap `i` is the whitespace before token `i`; gap `size`, after the
    * last token.
    */
  final class Tokens(val source: String, val all: Vector[SourceToken]) {
    private val starts = all.map(_.start)

    def size: Int = all.size
    def apply(index: Int): SourceToken = all(index)
    def text(index: Int): String = all(index).text(source)
    def kind(index: Int): Option[TokenKind] = all.lift(index).map(_.kind)
    def is(index: Int, spelled: String*): Boolean = index >= 0 && index < size && spelled.contains(text(index))

    /** The first token that starts at or after `offset`. */
    def at(offset: Int): Int = starts.search(offset).insertionPoint

    /** The tokens within `span`. */
    def within(span: SourceSpan): Range = at(span.start) until at(span.end)

    def gapStart(index: Int): Int = if index == 0 then 0 else all(index - 1).end
    def gapEnd(index: Int): Int = if index == size then source.length else all(index).start
    def gap(index: Int): String = source.substring(gapStart(index), gapEnd(index))
    def lineBreaks(index: Int): Int = gap(index).count(_ == '\n')

    /** The columns before token `index` in its line, a tab counting `tabWidth`. */
    def column(index: Int, tabWidth: Int = LayoutStyle.indentUnit): Int = {
      val start = all(index).start
      source.substring(source.lastIndexOf('\n', start - 1) + 1, start).map(char => if char == '\t' then tabWidth else 1).sum
    }

    /** The last token before `index` that is no comment. */
    def previousCode(index: Int): Option[Int] = (index - 1 to 0 by -1).find(kind(_) != Some(TokenKind.Comment))

    /** Each bracket's partner, both ways; brackets without one have none. */
    lazy val matching: Map[Int, Int] = all.indices.foldLeft((List.empty[Int], Map.empty[Int, Int])) { case ((open, pairs), index) =>
      kind(index) match {
        case Some(TokenKind.Open) => (index :: open, pairs)
        case Some(TokenKind.Close) => open match {
          case opener :: rest => (rest, pairs + (opener -> index) + (index -> opener))
          case Nil => (Nil, pairs)
        }
        case _ => (open, pairs)
      }
    }._2
  }

  /** The line breaks of a gap that had `breaks`, at most `maxBlankLines` of them blank. */
  def capped(breaks: Int, maxBlankLines: Int): Int = if breaks == 0 then 0 else 1 + (breaks - 1).min(maxBlankLines)

  /** A gap within a line as written: one space where it had whitespace. */
  def kept(tokens: Tokens, index: Int): String = if tokens.gap(index).isEmpty then "" else " "

  /** Whether gap `index` lies within `within` (always without one) and outside the `frozen` ranges: only those are
    * laid out.
    */
  def editable(tokens: Tokens, within: Option[SourceSpan], frozen: Seq[(Int, Int)] = Nil)(index: Int): Boolean = {
    val (start, end) = (tokens.gapStart(index), tokens.gapEnd(index))
    within.forall(span => start >= span.start && end <= span.end) && !frozen.exists((from, to) => start < to && end > from)
  }

  /** The lines the tokens start: those after a gap with line breaks, and the first. */
  final class Lines(breaks: Vector[Int]) {
    private val starts: Vector[Int] = breaks.indices.scanLeft(0)((start, index) => if breaks(index) > 0 then index else start).tail.toVector

    def startsLine(index: Int): Boolean = index == 0 || breaks(index) > 0

    /** The token that starts the line of token `index`. */
    def startOf(index: Int): Int = starts(index)
  }

  /** `tokens.source` laid out: each editable gap with `breaks` line breaks and `indent` spaces after them, or within a
    * line `spacing`; the text's leading whitespace dropped and its trailing whitespace one line break if it ends a line; a block comment that starts a line keeps its
    * later lines where they stood relative to its first. The other gaps stay as written.
    */
  def written(tokens: Tokens, laidOut: Int => Boolean, breaks: Vector[Int], indent: Int => Int, spacing: Int => String): String = {
    def gap(index: Int): String =
      if !laidOut(index) then tokens.gap(index)
      else if index == 0 then ""
      else if index == tokens.size then (if tokens.lineBreaks(index) > 0 then "\n" else "")
      else if breaks(index) > 0 then "\n" * breaks(index) + " " * indent(index)
      else spacing(index)
    def token(index: Int): String = {
      val text = tokens.text(index)
      if index > 0 && laidOut(index) && breaks(index) > 0 && tokens(index).kind == TokenKind.Comment then
        shiftedLines(text, indent(index) - tokens.column(index))
      else text
    }
    tokens.all.indices.map(index => gap(index) + token(index)).mkString + gap(tokens.size)
  }

  /** `text` with every line after its first moved by `delta` columns: as far as its leading whitespace allows leftwards. */
  private def shiftedLines(text: String, delta: Int): String = text.split("\n", -1).toVector match {
    case first +: rest if delta != 0 => (first +: rest.map { line =>
      if line.trim.isEmpty then line
      else if delta > 0 then " " * delta + line
      else line.drop(line.takeWhile(char => char == ' ' || char == '\t').length.min(-delta))
    }).mkString("\n")
    case _ => text
  }

  /** Whether `after` holds the tokens of `before` in their order, the lines of comments compared without indentation. */
  def sameTokens(before: Tokens, after: Tokens): Boolean = {
    def spelled(tokens: Tokens): Vector[(TokenKind, String)] = tokens.all.indices.toVector.map(index =>
      tokens(index).kind -> (if tokens(index).kind == TokenKind.Comment then tokens.text(index).split("\n", -1).map(_.trim).mkString("\n")
        else tokens.text(index)))
    spelled(before) == spelled(after)
  }
}
