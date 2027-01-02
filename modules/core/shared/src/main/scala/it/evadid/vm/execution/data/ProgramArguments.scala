package it.evadid.vm.execution.data

import scala.annotation.tailrec
import scala.collection.immutable
import upickle.default.ReadWriter
import upickle.implicits.key

/** One operation on the list a call receives ([[it.evadid.vm.execution.ProgramValue.NumberList]]); indices start at 0. Reads record the
  * value they returned. The interpreter records reads, changes and counts; a `Swap` is two changes that exchange the
  * values of two positions ([[ListCommand.withSwaps]]).
  */
enum ListCommand derives ReadWriter {
  @key("Get")
  case Get(index: Int, value: Int)
  @key("Set")
  case Set(index: Int, value: Int)
  @key("Swap")
  case Swap(first: Int, second: Int)
  @key("Length")
  case Length(length: Int)

  /** The positions it reads. */
  def reads: immutable.Set[Int] = this match {
    case Get(index, _) => immutable.Set(index)
    case _ => immutable.Set.empty
  }

  /** The positions it changes. */
  def changes: immutable.Set[Int] = this match {
    case Set(index, _) => immutable.Set(index)
    case Swap(first, second) => immutable.Set(first, second)
    case _ => immutable.Set.empty
  }

  /** `list` after it. */
  def appliedTo(list: Vector[Int]): Vector[Int] = this match {
    case Set(index, value) => list.updated(index, value)
    case Swap(first, second) => list.updated(first, list(second)).updated(second, list(first))
    case _ => list
  }
}

object ListCommand {
  /** `commands` on a list starting as `initial`, with each two changes in a row that exchange the values of two
    * positions (and only those) as one swap: what `tausche(i, j)` written with a helper variable does.
    */
  def withSwaps(initial: Seq[Int], commands: Seq[ListCommand]): List[ListCommand] = {
    @tailrec
    def loop(list: Vector[Int], rest: List[ListCommand], done: List[ListCommand]): List[ListCommand] = rest match {
      case Set(i, a) :: tail if i >= 0 && i < list.size && (tail.dropWhile(_.isInstanceOf[Get]) match {
        case Set(j, b) :: _ => j != i && j >= 0 && j < list.size && list(i) == b && list(j) == a
        case _ => false
      }) =>
        val reads = tail.takeWhile(_.isInstanceOf[Get])
        val (Set(j, b) :: after) = tail.drop(reads.size): @unchecked
        loop(list.updated(i, a).updated(j, b), after, Swap(i, j) :: reads.reverse ::: done)
      case Set(i, a) :: tail => loop(if i >= 0 && i < list.size then list.updated(i, a) else list, tail, Set(i, a) :: done)
      case Swap(i, j) :: tail => loop(list.updated(i, list(j)).updated(j, list(i)), tail, Swap(i, j) :: done)
      case other :: tail => loop(list, tail, other :: done)
      case Nil => done.reverse
    }

    loop(initial.toVector, commands.toList, Nil)
  }
}

/** A 9×9 grid in row order. Givens (the nonzero cells of the puzzle) cannot be changed by a program. */
final case class SudokuGrid(cells: Vector[Int], givens: Set[Int]) derives ReadWriter {
  require(cells.size == 81 && cells.forall(value => value >= 0 && value <= 9), "A sudoku has 81 cells holding 0 to 9.")

  def apply(row: Int, column: Int): Int = cells(row * 9 + column)

  def updated(row: Int, column: Int, value: Int): SudokuGrid = copy(cells = cells.updated(row * 9 + column, value))

  def rows: Seq[Seq[Int]] = cells.grouped(9).toSeq

  def isComplete: Boolean = !cells.contains(0)

  /** Every row, column and 3×3 block contains each nonzero digit at most once. */
  def isConsistent: Boolean = {
    def unique(indices: Seq[Int]) = {
      val values = indices.map(cells).filter(_ != 0);
      values.distinct.size == values.size
    }

    (0 until 9).forall(i => unique((0 until 9).map(i * 9 + _)) && unique((0 until 9).map(_ * 9 + i)) &&
      unique(for r <- 0 until 3; c <- 0 until 3 yield ((i / 3) * 3 + r) * 9 + (i % 3) * 3 + c))
  }

  /** A complete, consistent grid that keeps all givens of `puzzle`. */
  def solves(puzzle: SudokuGrid): Boolean =
    isComplete && isConsistent && puzzle.givens.forall(index => cells(index) == puzzle.cells(index))
}

object SudokuGrid {
  /** The grid of 81 cells, row by row; its nonzero cells are the givens. */
  def of(cells: Seq[Int]): SudokuGrid = SudokuGrid(cells.toVector, cells.indices.filter(cells(_) != 0).toSet)

  /** Parses nine rows of digits; `0` or `.` marks an empty cell. Nonzero cells become givens. */
  def parse(rows: String*): SudokuGrid = {
    val digits = rows.mkString.filterNot(_.isWhitespace).map(ch => if ch == '.' then 0 else ch.asDigit).toVector
    SudokuGrid(digits, digits.indices.filter(digits(_) != 0).toSet)
  }

  val default: SudokuGrid = parse(
    "53.678912", "672195348", "198342567",
    "859761423", "426.53791", "713924856",
    "961537284", "287419635", "34528617.")
}

