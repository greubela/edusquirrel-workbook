package it.evadid.core.datastructures.graph

/** The variables 0 to `variables` - 1, each at least 0 and within `bounds`, for which `goal` is greatest: each of its
  * and the bounds' maps holds the factors of the variables in a sum.
  */
final case class LinearProgram(variables: Int, bounds: Seq[LinearProgram.Bound], goal: Map[Int, Double]) {

  import LinearProgram.*

  /** The values by the simplex method, first to some valid ones, then to the best; none where there are none, no best
    * or none found within [[maxSteps]].
    *
    * Exception to the repository's state rule, for performance: the table and its names are arrays changed in place,
    * as a new table for each step takes over ten times as long and would be felt while typing. They never leave this
    * method.
    */
  lazy val solution: Option[Vector[Double]] = {
    val width = variables + 1
    val height = bounds.size + 1
    // Row 0 holds the goal, column 0 the rows' values; a row's name is the variable it holds the value of.
    val table = new Array[Double](width * height)
    val rowNames = Array.tabulate(height)(variables + _)
    val columnNames = Array.tabulate(width)(_ - 1)
    goal.foreach((variable, factor) => table(variable + 1) = factor)
    bounds.zipWithIndex.foreach { (bound, index) =>
      table((index + 1) * width) = bound.most
      bound.sum.foreach((variable, factor) => table((index + 1) * width + variable + 1) = factor)
    }

    def at(row: Int, column: Int): Double = table(row * width + column)

    /** The index from 1 on, below `end`, with the least finite value. */
    def least(end: Int)(value: Int => Double): Option[Int] = {
      @annotation.tailrec
      def go(index: Int, best: Option[Int], known: Double): Option[Int] =
        if index == end then best
        else {
          val found = value(index)
          if found < known then go(index + 1, Some(index), found) else go(index + 1, best, known)
        }
      go(1, None, Double.PositiveInfinity)
    }

    def pivot(row: Int, column: Int): Unit = {
      val quotient = at(row, column)
      val filled = Array.range(0, width).filter(index => index != column && at(row, index) != 0)
      filled.foreach(index => table(row * width + index) /= quotient)
      table(row * width + column) = 1 / quotient
      (0 until height).foreach { other =>
        val factor = at(other, column)
        if other != row && factor != 0 then {
          filled.foreach(index => table(other * width + index) -= factor * at(row, index))
          table(other * width + column) = -factor / quotient
        }
      }
      val name = rowNames(row)
      rowNames(row) = columnNames(column)
      columnNames(column) = name
    }

    @annotation.tailrec
    def solved(steps: Int): Boolean = {
      def when(holds: Boolean, value: => Double): Double = if holds then value else Double.PositiveInfinity
      val broken = least(height)(row => when(at(row, 0) < -precision, at(row, 0)))
      val column = broken.fold(least(width)(index => when(at(0, index) > precision, -at(0, index))))(row =>
        least(width)(index => when(at(row, index) < -precision, at(0, index) / at(row, index))))
      val row = broken.orElse(column.flatMap(chosen => least(height)(index => when(at(index, chosen) > precision, at(index, 0) / at(index, chosen)))))
      (row, column) match {
        case (Some(leaving), Some(entering)) if steps > 0 =>
          pivot(leaving, entering)
          solved(steps - 1)
        case _ => broken.isEmpty && column.isEmpty
      }
    }

    Option.when(solved(maxSteps)) {
      val values = rowNames.indices.map(row => rowNames(row) -> at(row, 0)).toMap
      Vector.tabulate(variables)(values.getOrElse(_, 0.0))
    }
  }
}

object LinearProgram {
  /** That `sum` is at most `most`. */
  final case class Bound(sum: Map[Int, Double], most: Double)

  private val precision = 1e-8

  /** Ends the rare programs whose steps would go round in circles; drawings of a hundred boxes take some hundred. */
  private val maxSteps = 5000
}
