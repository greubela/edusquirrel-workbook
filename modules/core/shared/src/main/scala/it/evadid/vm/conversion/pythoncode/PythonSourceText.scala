package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.{SourceLayout, SourceSpan, SourceText, TokenKind}

import scala.annotation.tailrec

/** The text [[PythonGrammar]] reads: line endings and tabs normalized, the common indentation removed and logical lines
  * joined, with an explicit map back to the original UTF-16 offsets, so that spans refer to the text as written.
  */
private[pythoncode] final case class PythonSourceText(text: String, offsets: Vector[Int], end: Int) {
  def originalOffset(index: Int): Int = offsets.lift(index).getOrElse(end)

  /** The normalized text of the original characters `span` covers, without trailing whitespace: the text of unsupported
    * constructs and classes as the lowering reports them.
    */
  def between(span: SourceSpan): String =
    text.substring(firstAtOrAfter(span.start), firstAtOrAfter(span.end)).replaceAll("\\s+$", "")

  /** The first normalized index whose original offset is at least `offset` (offsets never decrease). */
  private def firstAtOrAfter(offset: Int): Int = {
    @tailrec def search(low: Int, high: Int): Int =
      if low >= high then low
      else {
        val middle = (low + high) / 2
        if offsets(middle) < offset then search(middle + 1, high) else search(low, middle)
      }

    search(0, text.length)
  }
}

private[conversion] object PythonSourceText {
  /** The columns a tab indents, as the grammar reads it. */
  val tabWidth: Int = 4

  /** Line endings as `\n` and tabs as [[tabWidth]] spaces, e.g. for rows that must match the parsed text's. */
  def withNormalizedLineEndingsAndTabs(source: String): String =
    SourceText.withNormalizedLineEndings(source).replace("\t", " " * tabWidth)

  private[pythoncode] def apply(source: String): PythonSourceText = {
    val normalized = joinLines(source.indices.flatMap { index =>
      source(index) match {
        case '\n' if index > 0 && source(index - 1) == '\r' => Vector.empty
        case '\r' => Vector('\n' -> index)
        case '\t' => Vector.fill(tabWidth)(' ' -> index)
        case char => Vector(char -> index)
      }
    }.toVector)
    val breaks = normalized.indices.filter(index => normalized(index)._1 == '\n').toVector
    val lines = (0 +: breaks.map(_ + 1)).zip(breaks.map(_ + 1) :+ normalized.size)
      .map((start, end) => normalized.slice(start, end))
    val indent = lines.filter(_.exists((char, _) => !char.isWhitespace))
      .map(_.takeWhile(_._1 == ' ').size).minOption.getOrElse(0)
    val dedented = lines.flatMap(line => line.drop(indent.min(line.takeWhile(_._1 != '\n').size)))
    val trimmed = dedented.dropWhile(_._1 <= ' ').reverse.dropWhile(_._1 <= ' ').reverse
    val end = trimmed.lastOption.fold(0)(_._2 + 1)
    PythonSourceText(trimmed.map(_._1).mkString + "\n", trimmed.map(_._2) :+ end, end)
  }

  /** What the scan found: brackets that close, comments, backslash continuations and line breaks inside strings. */
  private final case class Scan(closed: Seq[(Int, Int)], comments: Seq[(Int, Int)], continuations: Seq[Int], stringBreaks: Set[Int])

  /** The tokens of `text` ([[PythonTokens]]) as the line joining needs them. */
  private def scan(text: String): Scan = {
    val tokens = SourceLayout.Tokens(text, PythonTokens.scan(text))

    def of(kind: TokenKind) = tokens.all.filter(_.kind == kind)

    Scan(tokens.matching.toSeq.filter(_ < _).map((open, close) => tokens(open).start -> tokens(close).start),
      of(TokenKind.Comment).map(comment => comment.start -> comment.end), of(TokenKind.Continuation).map(_.start),
      of(TokenKind.Literal).flatMap(literal => (literal.start until literal.end).filter(text.charAt(_) == '\n')).toSet)
  }

  /** Python's line joining as spaces, so that each logical line is one line of text: line breaks inside brackets that
    * close (with comments there, which would otherwise swallow the joined code) and after a backslash. Breaks inside
    * strings and inside brackets that never close stay, so an unfinished line keeps its own error.
    */
  private def joinLines(chars: Vector[(Char, Int)]): Vector[(Char, Int)] = {
    val text = chars.map(_._1)
    val found = scan(text.mkString)
    val deltas = found.closed.flatMap((open, close) => Seq((open + 1) -> 1, close -> -1)).groupMapReduce(_._1)(_._2)(_ + _)
    val depth = text.indices.scanLeft(0)((current, index) => current + deltas.getOrElse(index, 0)).tail
    val blanked = found.comments.filter((start, _) => depth(start) > 0).flatMap((start, end) => start until end).toSet ++
      found.continuations.flatMap(index => Seq(index, index + 1))
    chars.zipWithIndex.map { case ((char, offset), index) =>
      if blanked(index) || (char == '\n' && depth(index) > 0 && !found.stringBreaks(index)) then
        ' ' -> offset
      else char -> offset
    }
  }
}
