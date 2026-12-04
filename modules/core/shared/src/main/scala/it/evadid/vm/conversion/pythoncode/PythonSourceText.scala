package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.SourceSpan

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
  /** Line endings as `\n` and tabs as four spaces, e.g. for rows that must match the parsed text's. */
  def withNormalizedLineEndingsAndTabs(source: String): String =
    source.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")

  private[pythoncode] def apply(source: String): PythonSourceText = {
    val normalized = joinLines(source.indices.flatMap { index => source(index) match {
      case '\n' if index > 0 && source(index - 1) == '\r' => Vector.empty
      case '\r' => Vector('\n' -> index)
      case '\t' => Vector.fill(4)(' ' -> index)
      case char => Vector(char -> index)
    }}.toVector)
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
  private final case class Scan(closed: List[(Int, Int)] = Nil, comments: List[(Int, Int)] = Nil, continuations: List[Int] = Nil,
      stringBreaks: Set[Int] = Set.empty)

  /** Python's line joining as spaces, so that each logical line is one line of text: line breaks inside brackets that
    * close (with comments there, which would otherwise swallow the joined code) and after a backslash. Breaks inside
    * strings and inside brackets that never close stay, so an unfinished line keeps its own error.
    */
  private def joinLines(chars: Vector[(Char, Int)]): Vector[(Char, Int)] = {
    val text = chars.map(_._1)
    val found = scan(text, 0, Nil, None, None, Scan())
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

  /** Scans code, strings (`quote`) and comments (from `comment`); `open` are the unclosed brackets, innermost first. */
  @tailrec
  private def scan(text: Vector[Char], index: Int, open: List[Int], quote: Option[String], comment: Option[Int], found: Scan): Scan =
    if index >= text.size then comment.fold(found)(start => found.copy(comments = (start, text.size) :: found.comments))
    else {
      val char = text(index)
      (quote, comment) match {
        case (_, Some(start)) =>
          if char == '\n' then scan(text, index, open, None, None, found.copy(comments = (start, index) :: found.comments))
          else scan(text, index + 1, open, None, comment, found)
        case (Some(delimiter), _) =>
          if char == '\\' then scan(text, index + 2, open, quote, None, found.copy(stringBreaks = found.stringBreaks + (index + 1)))
          else if text.slice(index, index + delimiter.length).mkString == delimiter then scan(text, index + delimiter.length, open, None, None, found)
          else if char == '\n' && delimiter.length == 1 then scan(text, index + 1, open, None, None, found)
          else if char == '\n' then scan(text, index + 1, open, quote, None, found.copy(stringBreaks = found.stringBreaks + index))
          else scan(text, index + 1, open, quote, None, found)
        case _ => char match {
          case '#' => scan(text, index + 1, open, None, Some(index), found)
          case '"' | '\'' =>
            val delimiter = if text.slice(index, index + 3).forall(_ == char) && index + 2 < text.size then char.toString * 3 else char.toString
            scan(text, index + delimiter.length, open, Some(delimiter), None, found)
          case '(' | '[' | '{' => scan(text, index + 1, index :: open, None, None, found)
          case ')' | ']' | '}' => open match {
            case start :: rest => scan(text, index + 1, rest, None, None, found.copy(closed = (start, index) :: found.closed))
            case Nil => scan(text, index + 1, Nil, None, None, found)
          }
          case '\\' if text.lift(index + 1).contains('\n') =>
            scan(text, index + 2, open, None, None, found.copy(continuations = index :: found.continuations))
          case _ => scan(text, index + 1, open, None, None, found)
        }
      }
    }
}
