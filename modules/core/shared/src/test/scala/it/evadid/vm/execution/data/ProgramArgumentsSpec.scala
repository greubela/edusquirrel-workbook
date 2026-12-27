package it.evadid.vm.execution.data

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

class ProgramArgumentsSpec extends FunSuite {
  private val solved = SudokuGrid.parse("534678912", "672195348", "198342567", "859761423", "426853791",
    "713924856", "961537284", "287419635", "345286179")

  private val swapping = ProgrammingState.fromRaw(
    "def tausche(liste: list[int], i, j):\n    gemerkt = liste[i]\n    liste[i] = liste[j]\n    liste[j] = gemerkt\n\n" +
      "def sortiere(liste: list[int]):\n    for i in range(len(liste) - 1):\n        if liste[i] > liste[i + 1]:\n            tausche(liste, i, i + 1)\n" +
      "    liste[0] = liste[0]\n", Python).toBeExpression

  test("a called function receives a new list, whose operations and final items the run records") {
    val run = swapping.staticRun(ProgramEntry.Call(FunctionReference("sortiere"), Seq(ProgramValue.NumberList(Seq(3, 1, 2)))))
    assert(run.completed, run.status.toString)
    assertEquals(run.argumentLists, Vector(Vector(1.0, 2.0, 3.0)))
    assertEquals(run.listCommands.take(4), List(ListCommand.Length(3), ListCommand.Get(0, 3), ListCommand.Get(1, 1), ListCommand.Get(0, 3)))
    assert(run.listCommands.contains(ListCommand.Set(0, 1)) && run.listCommands.contains(ListCommand.Set(1, 3)))
  }

  test("two changes in a row that exchange two values are one swap; other changes stay changes") {
    val run = swapping.staticRun(ProgramEntry.Call(FunctionReference("sortiere"), Seq(ProgramValue.NumberList(Seq(3, 1, 2)))))
    val commands = ListCommand.withSwaps(Seq(3, 1, 2), run.listCommands)
    assertEquals(commands.collect { case swap: ListCommand.Swap => swap }, List(ListCommand.Swap(0, 1), ListCommand.Swap(1, 2)))
    assertEquals(commands.collect { case set: ListCommand.Set => set }, List(ListCommand.Set(0, 1)), "the closing assignment is no swap")
    assertEquals(ListCommand.withSwaps(Seq(5, 6), List(ListCommand.Set(0, 7), ListCommand.Set(1, 5))),
      List(ListCommand.Set(0, 7), ListCommand.Set(1, 5)), "changes that do not exchange values are no swap")
  }

  test("sudoku grids parse dots as empty cells and keep the given cells") {
    val grid = SudokuGrid.parse("5.3......", ".........", ".........", ".........", ".........", ".........", ".........", ".........", "........9")
    assertEquals((grid(0, 0), grid(0, 1), grid(0, 2), grid(8, 8)), (5, 0, 3, 9))
    assertEquals(grid.givens, Set(0, 2, 80))
    assertEquals(grid.updated(0, 1, 7)(0, 1), 7)
    intercept[IllegalArgumentException](SudokuGrid(Vector.fill(80)(0), Set.empty))
    intercept[IllegalArgumentException](SudokuGrid(Vector.fill(81)(10), Set.empty))
  }

  test("sudoku consistency detects repeats in rows, columns and blocks separately") {
    val empty = SudokuGrid(Vector.fill(81)(0), Set.empty)
    assert(empty.isConsistent && !empty.isComplete)
    assert(!empty.updated(0, 0, 1).updated(0, 8, 1).isConsistent, "row")
    assert(!empty.updated(0, 0, 1).updated(8, 0, 1).isConsistent, "column")
    assert(!empty.updated(0, 0, 1).updated(2, 2, 1).isConsistent, "block")
    assert(empty.updated(0, 0, 1).updated(4, 4, 1).isConsistent, "different row, column and block")
  }

  test("a solution must be complete, consistent and keep the puzzle's givens") {
    assert(solved.solves(SudokuGrid.default))
    assert(!SudokuGrid.default.solves(SudokuGrid.default), "incomplete")
    val otherGiven = SudokuGrid(SudokuGrid.default.cells.updated(1, 9), SudokuGrid.default.givens)
    assert(!solved.solves(otherGiven), "a given differs from the solution")
  }
}
