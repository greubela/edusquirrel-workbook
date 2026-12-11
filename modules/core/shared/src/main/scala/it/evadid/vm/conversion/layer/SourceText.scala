package it.evadid.vm.conversion.layer

/** Text operations on (parts of) sources; nothing here parses. */
object SourceText {
  /** `source` without `ranges`; a range inside another one is removed with it. */
  def remove(source: String, ranges: Seq[(Int, Int)]): String = {
    val outer = ranges.sortBy(_._1).foldLeft(Vector.empty[(Int, Int)]) { (kept, next) =>
      if kept.lastOption.exists(_._2 >= next._2) then kept else kept :+ next
    }
    outer.reverse.foldLeft(source) { case (text, (start, end)) => text.take(start) + text.drop(end) }
  }

  /** `source` with each range `[start, end)` replaced by its text, applied from the last one so earlier offsets stay;
    * the ranges do not overlap.
    */
  def replaced(source: String, replacements: Seq[(Int, Int, String)]): String =
    replacements.sortBy(-_._1).foldLeft(source) { case (text, (start, end, by)) => text.substring(0, start) + by + text.substring(end) }

  /** `source` with `[start, end)` replaced by `by`. */
  def replaced(source: String, start: Int, end: Int, by: String): String = replaced(source, Seq((start, end, by)))

  /** `source` with `\r\n` and `\r` line endings as `\n`, as Java and Python read them, in literals too. */
  def withNormalizedLineEndings(source: String): String = source.replace("\r\n", "\n").replace('\r', '\n')

  /** Removes shared leading spaces and tabs; unlike Python's tokenizer it keeps tabs in the text. */
  def dedent(source: String): String = {
    val lines = withNormalizedLineEndings(source).split("\n", -1).toVector
    val indent = lines.filter(_.trim.nonEmpty).map(_.takeWhile(c => c == ' ' || c == '\t').length).minOption.getOrElse(0)
    lines.map(_.drop(indent)).mkString("\n").trim
  }

  /** Maps `offset` in `from` to the same place in `to`, which holds the same lines with other indentation (a Python
    * method with or without its class indentation, as [[dedent]] and [[indentedLike]] give); identical texts map to the
    * same offset.
    */
  def reindentedOffset(from: String, to: String, offset: Int): Int = {
    def indent(line: String) = line.takeWhile(c => c == ' ' || c == '\t').length
    val (fromLines, toLines) = (from.split("\n", -1).toVector, to.split("\n", -1).toVector)
    val line = from.take(offset).count(_ == '\n').min(toLines.size - 1)
    val column = offset - (from.lastIndexOf('\n', offset - 1) + 1)
    val target = toLines(line)
    toLines.take(line).map(_.length + 1).sum +
      (column + indent(target) - fromLines.lift(line).fold(0)(indent)).max(0).min(target.length)
  }

  /** A [[dedent]]ed declaration `draft` at the indentation (and final line break) of the declaration `original`. */
  def indentedLike(draft: String, original: String): String = {
    val indent = original.takeWhile(c => c == ' ' || c == '\t')
    val body = draft.linesIterator.map(line => if line.isEmpty then "" else indent + line).mkString("\n")
    body + (if original.endsWith("\n") then "\n" else "")
  }

  /** The start of the line `offset` is on, when only spaces and tabs precede `offset` there; otherwise `offset`. */
  def indentationStart(source: String, offset: Int): Int = {
    val lineStart = source.lastIndexOf('\n', offset - 1) + 1
    if source.substring(lineStart, offset).forall(c => c == ' ' || c == '\t') then lineStart else offset
  }

  /** Indents every non-empty line, so blank lines carry no trailing whitespace. */
  def indent(source: String, spaces: Int = LayoutStyle.indentUnit): String =
    source.linesIterator.map(line => if line.isEmpty then line else " " * spaces + line).mkString("\n")

  /** `source` with the characters of `ranges` turned into spaces; line breaks and offsets are kept. */
  def blank(source: String, ranges: Iterable[(Int, Int)]): String =
    if ranges.isEmpty then source
    else source.indices.map(index => source(index) match {
      case char @ ('\n' | '\r') => char
      case char => if ranges.exists((start, end) => start <= index && index < end) then ' ' else char
    }).mkString

  /** The text without whitespace, to compare sources regardless of layout. */
  def compact(text: String): String = text.filterNot(_.isWhitespace)
}
