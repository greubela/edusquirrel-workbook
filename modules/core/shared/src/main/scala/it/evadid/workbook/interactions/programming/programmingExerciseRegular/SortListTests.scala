package it.evadid.workbook.interactions.programming.programmingExerciseRegular

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.workbook.abstractions.{ElementId, InteractionEditorLabel}
import it.evadid.vm.execution.{ProgramEntry, ProgramValue}
import upickle.default.*
import upickle.implicits.key

/** How a sorting solution must work, beyond producing the sorted list. */
enum SortingMethod derives ReadWriter {
  /** Any operations, as long as the list ends sorted. */
  @key("AnyMethod")
  case AnyMethod
  /** Values only move by swapping two positions. */
  @key("SwapsOnly")
  case SwapsOnly
  /** Only neighbouring swaps, exactly one per inversion (bubble or insertion sort by swapping). */
  @key("BubbleSort")
  case BubbleSort
}

/** The tests of a sorting exercise ([[it.evadid.workbook.interactions.programming.ProgrammingExercise.sortList]]): the
  * program's sort function sorts the list it receives ascending (in Snap: a block of that name with a list input); one
  * test per test list calls it and checks the sorted result and the [[SortingMethod]].
  */
object SortListTests {
  val defaultExample: Seq[Int] = Seq(5, 1, 4, 2, 8)
  /** Typical and edge cases: unsorted, reversed, already sorted, duplicates, one value, empty. */
  val defaultTestLists: Seq[Seq[Int]] = Seq(Seq(5, 1, 4, 2, 8), Seq(6, 5, 4, 3, 2, 1), Seq(1, 2, 3, 4), Seq(3, 1, 3, 2, 1), Seq(42), Seq())
  val defaultLanguages: Seq[ProgrammingLanguage] = Seq(Python, Java)
  /** Console output. */
  val defaultDependencies: Seq[BeDependency] = Seq(KnownDependencies.system)

  /** The checks every sort test applies besides the sorted result. */
  def methodExpectations(method: SortingMethod, list: Seq[Int]): Seq[DataExpectation] = method match {
    case SortingMethod.AnyMethod => Nil
    case SortingMethod.SwapsOnly => Seq(DataExpectation.OnlySwapChanges)
    case SortingMethod.BubbleSort => Seq(DataExpectation.OnlyAdjacentSwaps, DataExpectation.SwapCount(ProgramDataTestGrader.inversions(list)))
  }

  /** One test per list of `testLists`, each calling `sortFunction` on it. */
  def graders(elementId: ElementId, sortFunction: String, testLists: Seq[Seq[Int]], method: SortingMethod): Seq[ProgramDataTestGrader] =
    testLists.zipWithIndex.map { (list, index) =>
      ProgramDataTestGrader(s"${elementId.text}-sort-$index", InteractionEditorLabel.SortSteps("TestList"),
        ProgramEntry.call(sortFunction, ProgramValue.NumberList(list)), DataExpectation.ListEquals(list.sorted) +: methodExpectations(method, list),
        publicDescriptionArguments = Map("list" -> list.mkString("[", ", ", "]")))
    }
}
