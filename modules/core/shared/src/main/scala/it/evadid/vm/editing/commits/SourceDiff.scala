package it.evadid.vm.editing.commits

import it.evadid.vm.conversion.layer.SourceLines

import scala.annotation.tailrec

/** The uncommitted changes of a source: the regions where the text an editor shows (`shown`) differs from the committed
  * text the changes refer to (`committed`). Lines are compared first; within each run of differing lines, the common
  * start and end of its text stay unchanged.
  */
object SourceDiff {
  /** A position as offset, line and column (both from 1). */
  final case class Position(offset: Int, line: Int, column: Int)

  /** `[start, end)` of one text. */
  final case class Region(start: Position, end: Position) {
    def isEmpty: Boolean = start.offset == end.offset
  }

  enum Kind {
    /** Characters to be added: the committed region is empty. */
    case Added
    /** Characters removed: the shown region is empty. */
    case Removed
    /** Some characters removed and others added. */
    case Changed
  }

  /** One continuous region of change, in the shown and in the committed text. */
  final case class Span(kind: Kind, shown: Region, committed: Region)

  /** The changes from `committed` to `shown`, in text order. */
  def spans(committed: String, shown: String): Vector[Span] = {
    val (before, after) = (Lines(committed), Lines(shown))
    hunks(before.lines, after.lines).flatMap { case ((fromLine, toLine), (fromShown, toShown)) =>
      val (start, end) = (before.offset(fromLine), before.offset(toLine))
      val (shownStart, shownEnd) = (after.offset(fromShown), after.offset(toShown))
      val (oldText, newText) = (committed.substring(start, end), shown.substring(shownStart, shownEnd))
      val prefix = oldText.iterator.zip(newText.iterator).takeWhile(_ == _).size
      val suffix = oldText.reverseIterator.zip(newText.reverseIterator).takeWhile(_ == _).size
        .min(oldText.length - prefix).min(newText.length - prefix)
      val old = (start + prefix, end - suffix)
      val now = (shownStart + prefix, shownEnd - suffix)
      Option.when(old._1 != old._2 || now._1 != now._2) {
        val kind = if old._1 == old._2 then Kind.Added else if now._1 == now._2 then Kind.Removed else Kind.Changed
        Span(kind, Region(after.position(now._1), after.position(now._2)), Region(before.position(old._1), before.position(old._2)))
      }
    }
  }

  /** The shown line of each committed line that is unchanged; a changed committed line maps to the first shown line of
    * its change.
    */
  def shownLine(committed: String, shown: String): Int => Int = {
    val (before, after) = (Lines(committed), Lines(shown))
    val changes = hunks(before.lines, after.lines)
    line => {
      val index = line - 1
      // Lines before a change keep their distance to its start.
      val preceding = changes.takeWhile(_._1._1 <= index).lastOption
      preceding match {
        case Some(((from, to), (shownFrom, shownTo))) if index < to => shownFrom + 1
        case Some(((_, to), (_, shownTo))) => shownTo + (index - to) + 1
        case None => line
      }
    }
  }

  /** `ours` and `theirs`, both changed from `base`, merged line by line: a change of only one side is taken, also next
    * to a change of the other; where both change the same lines or insert at the same place, `ours` is taken there and
    * `theirs` is dropped. Equal changes count once.
    */
  def merged(base: String, ours: String, theirs: String): String = {
    val (lines, own, other) = (Lines(base).lines, Lines(ours).lines, Lines(theirs).lines)
    /** A change of `[from, to)` of the base lines into `by`. */
    final case class Edit(from: Int, to: Int, by: Vector[String], mine: Boolean)

    def edits(side: Vector[String], mine: Boolean) =
      hunks(lines, side).map { case ((from, to), (sideFrom, sideTo)) => Edit(from, to, side.slice(sideFrom, sideTo), mine) }

    val all = (edits(own, true) ++ edits(other, false)).sortBy(edit => (edit.from, edit.to))

    // Changes of the same base lines, or insertions at the same place (whose order is open), form one cluster; changes
    // of adjoining lines apply one after the other.
    def collides(last: Vector[Edit], edit: Edit) =
      edit.from < last.map(_.to).max || (edit.from == edit.to && last.exists(other => other.from == edit.from && other.to == edit.from))

    val clusters = all.foldLeft(Vector.empty[Vector[Edit]]) { (found, edit) =>
      found.lastOption match {
        case Some(last) if collides(last, edit) => found.init :+ (last :+ edit)
        case _ => found :+ Vector(edit)
      }
    }
    val chosen = clusters.flatMap { cluster =>
      val (mine, theirsOnly) = cluster.partition(_.mine)
      if mine.isEmpty then theirsOnly else mine
    }
    val (rest, at) = chosen.foldLeft((Vector.empty[String], 0)) { case ((out, next), edit) =>
      (out ++ lines.slice(next, edit.from) ++ edit.by, edit.to)
    }
    (rest ++ lines.drop(at)).mkString
  }

  /** The text's lines (each with its line break) and the offsets they start at. */
  private final case class Lines(text: String) {
    private val source = SourceLines(text)
    val lines: Vector[String] = (1 to source.lineCount).map(line => text.substring(offset(line - 1), offset(line))).toVector

    /** The offset 0-based `line` starts at; the text's length past the last line. */
    def offset(line: Int): Int = if line < source.lineCount then source.offset(line + 1, 1) else text.length

    def position(offset: Int): Position = Position(offset, source.line(offset), source.column(offset))
  }

  /** The runs of differing items (lines, statements), as `[from, to)` of the committed and of the shown items (a longest
    * common subsequence; programs are small).
    */
  private[commits] def hunks(before: Vector[String], after: Vector[String]): Vector[((Int, Int), (Int, Int))] = {
    val (n, m) = (before.size, after.size)
    // common(i)(j): the longest common subsequence of before.drop(i) and after.drop(j).
    val common = Array.ofDim[Int](n + 1, m + 1)
    for i <- (n - 1) to 0 by -1; j <- (m - 1) to 0 by -1 do
      common(i)(j) = if before(i) == after(j) then common(i + 1)(j + 1) + 1 else common(i + 1)(j).max(common(i)(j + 1))

    @tailrec
    def walk(i: Int, j: Int, start: Option[(Int, Int)], found: Vector[((Int, Int), (Int, Int))]): Vector[((Int, Int), (Int, Int))] = {
      def closed = start.fold(found)((from, shownFrom) => found :+ ((from, i), (shownFrom, j)))

      if i == n && j == m then closed
      else if i < n && j < m && before(i) == after(j) then walk(i + 1, j + 1, None, closed)
      else {
        val opened = start.orElse(Some((i, j)))
        if j < m && (i == n || common(i)(j + 1) >= common(i + 1)(j)) then walk(i, j + 1, opened, found)
        else walk(i + 1, j, opened, found)
      }
    }

    walk(0, 0, None, Vector.empty)
  }
}
