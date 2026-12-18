package it.evadid.vm.conversion.layer

import scala.collection.Searching

/** Characters `[start, end)` of a source with the 1-based lines of its first and last character. */
final case class SourceSpan(start: Int, end: Int, startLine: Int, endLine: Int) derives upickle.default.ReadWriter {
  require(start >= 0 && end >= start && startLine >= 1 && endLine >= startLine, s"Invalid source span $this.")

  def text(source: String): String = source.substring(start, end)

  /** A preserved fragment without the surrounding statement's indentation. */
  def relativeText(source: String): String = {
    val indent = source.substring(SourceLines.lineStart(source, start), start).takeWhile(ch => ch == ' ' || ch == '\t')
    SourceText.dedent(indent + text(source))
  }

  def contains(other: SourceSpan): Boolean = start <= other.start && other.end <= end

  def contains(offset: Int): Boolean = start <= offset && offset < end
}

/** Line starts of one source: offsets become 1-based lines and columns. `\r\n`, `\r` and `\n` end lines. This is the
  * only place that decides where lines start and end; everything that maps offsets to lines or columns uses it.
  */
final class SourceLines(source: String) {
  private val starts: Vector[Int] = 0 +: source.indices.collect { case index if SourceLines.endsBreak(source, index) => index + 1 }.toVector

  /** The line of the character at `offset` (the last line for the end of the source). */
  def line(offset: Int): Int = {
    val searched = starts.search(offset.max(0))
    searched match {
      case Searching.Found(index) => index + 1
      case Searching.InsertionPoint(index) => index
    }
  }

  /** The 1-based column of `offset` on its line. */
  def column(offset: Int): Int = offset - lineStart(offset) + 1

  /** The offset the line of `offset` starts at. */
  def lineStart(offset: Int): Int = starts(line(offset) - 1)

  /** The offset of 1-based `line` and `column`, within the source. */
  def offset(line: Int, column: Int): Int =
    starts.lift(line - 1).fold(source.length)(start => (start + column - 1).min(source.length).max(0))

  /** The text of 1-based `line` without its line break; empty past the last line. */
  def lineText(line: Int): String =
    starts.lift(line - 1).fold("")(start => source.substring(start, SourceLines.lineEnd(source, start)))

  def span(start: Int, end: Int): SourceSpan = SourceSpan(start, end, line(start), line(if end > start then end - 1 else start))

  def lineCount: Int = starts.size
}

object SourceLines {
  /** Whether the character at `index` is the last one of a line break. */
  private def endsBreak(source: String, index: Int): Boolean =
    source(index) == '\n' || (source(index) == '\r' && !source.lift(index + 1).contains('\n'))

  /** The offset the line of `offset` starts at, without indexing the whole source. */
  def lineStart(source: String, offset: Int): Int =
    (offset.min(source.length) - 1 to 0 by -1).find(endsBreak(source, _)).fold(0)(_ + 1)

  /** The offset of the line break that ends the line of `offset`, or the source's length on the last line. */
  def lineEnd(source: String, offset: Int): Int = {
    val end = source.indexWhere(char => char == '\n' || char == '\r', lineStart(source, offset))
    if end < 0 then source.length else end
  }
}
