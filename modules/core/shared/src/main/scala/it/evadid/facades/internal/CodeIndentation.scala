package it.evadid.facades.internal

import scala.annotation.tailrec

/** VS Code's indentation on Enter and on a closing brace, decided from the text around the cursor only,
  * so it also holds in method snippets and unfinished code that a syntax tree cannot parse; and the repair of
  * Python indentation that Python would reject ([[pythonRepairs]]).
  */
private[evadid] object CodeIndentation {
  private val closers = Map('{' -> '}', '(' -> ')', '[' -> ']')
  private val pythonDedent = "\\s*(return|pass|break|continue|raise)\\b.*".r

  /** Replace `deleteBefore` characters before the cursor and the selection by `insert`; the cursor ends `cursor` characters into it. */
  final case class Edit(deleteBefore: Int, insert: String, cursor: Int)

  private def leading(line: String): String = line.takeWhile(c => c == ' ' || c == '\t')

  /** The text with string contents and line comments blanked, line by line and keeping every position,
    * so brackets, colons and keywords inside them do not count.
    */
  private[internal] def code(text: String, python: Boolean): String = {
    @tailrec def mask(index: Int, quote: Option[Char], comment: Boolean, masked: List[String]): String =
      if index >= text.length then masked.reverse.mkString
      else {
        val c = text(index)
        // The characters consumed, their masked text, the open quote and whether a line comment continues.
        val (consumed, output, nextQuote, nextComment) = (
          if c == '\n' then (1, "\n", None, false)
          else if comment then (1, " ", quote, true)
          else quote match {
            case Some(open) =>
              if c == '\\' && index + 1 < text.length && text(index + 1) != '\n' then (2, "  ", quote, false)
              else if c == open then (1, c.toString, None, false)
              else (1, " ", quote, false)
            case None =>
              if c == '"' || c == '\'' then (1, c.toString, Some(c), false)
              else if (python && c == '#') || (!python && c == '/' && text.startsWith("//", index)) then (1, " ", None, true)
              else (1, c.toString, None, false)
          }): (Int, String, Option[Char], Boolean)
        mask(index + consumed, nextQuote, nextComment, output :: masked)
      }

    mask(0, None, comment = false, Nil)
  }

  private def unclosedBrace(text: String): Boolean = text.count(_ == '{') > text.count(_ == '}')

  def enter(before: String, after: String, unit: String, python: Boolean): Edit = {
    val lineBefore = before.substring(before.lastIndexOf('\n') + 1)
    val lineAfter = after.takeWhile(_ != '\n')
    val base = leading(lineBefore)
    val codeBefore = code(lineBefore, python)
    val opener = codeBefore.reverse.dropWhile(_.isWhitespace).headOption.filter(closers.contains)
    val indent =
      if opener.nonEmpty || (python && codeBefore.trim.endsWith(":")) then base + unit
      else if python && pythonDedent.matches(codeBefore) && base.endsWith(unit) then base.dropRight(unit.length)
      else base
    // Blank lines keep no trailing indentation.
    val deleteBefore = if lineBefore.isBlank then lineBefore.length else 0
    val closesHere = opener.exists(open => code(lineAfter, python).trim.headOption.contains(closers(open)))
    val insert =
      if closesHere then s"\n$indent\n$base"
      // An opened block gets its closing brace right away, as long as nothing closes it yet.
      else if opener.contains('{') && lineAfter.isBlank && unclosedBrace(code(before + after, python)) then s"\n$indent\n$base}"
      else s"\n$indent"
    Edit(deleteBefore, insert, 1 + indent.length)
  }

  /** Indentation for a closing brace typed on a blank line: that of the line opening its block. */
  def closingBrace(before: String, unit: String): Option[String] = {
    val lineStart = before.lastIndexOf('\n') + 1
    Option.when(before.substring(lineStart).isBlank) {
      val masked = code(before, python = false)
      val opening = (lineStart - 1 to 0 by -1).foldLeft((0, Option.empty[Int])) {
        case ((depth, found@Some(_)), _) => (depth, found)
        case ((depth, None), index) => masked(index) match {
          case '}' => (depth + 1, None)
          case '{' if depth == 0 => (depth, Some(index))
          case '{' => (depth - 1, None)
          case _ => (depth, None)
        }
      }._2
      opening.fold(leading(before.substring(lineStart)).dropRight(unit.length))(index =>
        leading(before.substring(before.lastIndexOf('\n', index) + 1)))
    }
  }

  /** Replace the first `width` characters of line `line` (from 0) by `indent`. */
  final case class Reindent(line: Int, width: Int, indent: String)

  /** Where a Python line scan stands: open brackets, an open string's quote, a backslash continuing the line and the
    * last character of code in the logical line so far.
    */
  private final case class PythonScan(depth: Int, quote: Option[String], continued: Boolean, last: Option[Char]) {
    def ended: Boolean = depth == 0 && quote.isEmpty && !continued
  }

  /** `scan` after `line`. */
  @tailrec private def scanPython(line: String, index: Int, scan: PythonScan): PythonScan =
    if index >= line.length then
      // A one-quote string ends with its line; a backslash outside strings continues the logical line.
      if scan.quote.exists(_.length == 1) then scan.copy(quote = None, continued = false)
      else scan.copy(continued = scan.quote.isEmpty && line.endsWith("\\"))
    else scan.quote match {
      case Some(quote) =>
        if line.startsWith(quote, index) then scanPython(line, index + quote.length, scan.copy(quote = None))
        else scanPython(line, index + (if line(index) == '\\' then 2 else 1), scan)
      case None => line(index) match {
        case '#' => scanPython(line, line.length, scan)
        case quote@('"' | '\'') =>
          val triple = quote.toString * 3
          val opened = if line.startsWith(triple, index) then triple else quote.toString
          scanPython(line, index + opened.length, scan.copy(quote = Some(opened), last = Some(quote)))
        case c if c.isWhitespace => scanPython(line, index + 1, scan)
        case c@('(' | '[' | '{') => scanPython(line, index + 1, scan.copy(depth = scan.depth + 1, last = Some(c)))
        case c@(')' | ']' | '}') => scanPython(line, index + 1, scan.copy(depth = (scan.depth - 1).max(0), last = Some(c)))
        case c => scanPython(line, index + 1, scan.copy(last = Some(c)))
      }
    }

  /** The indentation repairs that make `text`'s indentation valid Python, whether or not the result is meaningful:
    * a line indented after a colon stays deeper than its block's line and otherwise gets one `unit` more; any other
    * line moves to the deepest open block level not deeper than it, so an unexpected indent becomes the previous
    * line's level and an unmatched dedent the next enclosing level. Indentation with tabs becomes spaces. Blank and
    * comment lines, continuation lines (in brackets, strings or after a backslash) and the lines `kept` stay as they are;
    * a kept line counts as a statement at its indentation, even when blank (the line being typed).
    */
  def pythonRepairs(text: String, unit: String, kept: Int => Boolean): Seq[Reindent] = {
    // Open block levels, innermost first, whether the last logical line opened a block, and the repairs so far.
    final case class Levels(scan: PythonScan, open: List[Int], colon: Boolean, repairs: Vector[Reindent])
    text.split("\n", -1).zipWithIndex.foldLeft(Levels(PythonScan(0, None, continued = false, None), List(0), colon = false, Vector.empty)) {
      case (levels, (line, number)) =>
        val starts = levels.scan.ended
        val scan = scanPython(line, 0, if starts then levels.scan.copy(last = None) else levels.scan)
        val statement = starts && (scan.last.nonEmpty || kept(number))
        // A logical line spanning several lines decides on its colon where it ends.
        if !statement then levels.copy(scan = scan, colon = if !starts && scan.ended then scan.last.contains(':') else levels.colon)
        else {
          val lead = leading(line)
          val width = lead.foldLeft(0)((column, c) => if c == '\t' then (column / unit.length + 1) * unit.length else column + 1)
          val top = levels.open.head
          val target =
            if kept(number) then width
            else if levels.colon then (if width > top then width else top + unit.length)
            else levels.open.find(_ <= width).getOrElse(0)
          val outer = levels.open.dropWhile(_ > target)
          val open = if outer.headOption.contains(target) then outer else target :: outer
          val repairs = if kept(number) || (target == width && !lead.contains('\t')) then levels.repairs
          else levels.repairs :+ Reindent(number, lead.length, " " * target)
          Levels(scan, open, colon = scan.ended && scan.last.contains(':'), repairs)
        }
    }.repairs
  }
}
