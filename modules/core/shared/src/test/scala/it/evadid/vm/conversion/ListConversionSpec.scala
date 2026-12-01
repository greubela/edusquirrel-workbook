package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Lists and Java arrays share one form, the objects of the built-in `List` class; every language reads and prints
  * them through BeExpression, and they run alike.
  */
class ListConversionSpec extends FunSuite {
  private def python(source: String) = ProgrammingState.fromRaw(source, Python)
  private def java(main: String, members: String = "") =
    ProgrammingState.fromRaw(s"class Main {\n$members\npublic static void main(String[] args) {\n$main\n}\n}\n", Java)

  private val arrays = java(
    """int[] numbers = new int[3];
      |numbers[0] = 1;
      |int x = numbers[1];
      |int[] primes = {2, 3, 5};
      |System.out.println(primes[2] + numbers.length);""".stripMargin)

  test("Java arrays become lists: sized arrays start with the type's default, indices read and write items") {
    val printed = arrays.toPythonCode
    assert(printed.contains("numbers: list[int] = [0] * 3"), printed)
    assert(printed.contains("numbers[0] = 1"), printed)
    assert(printed.contains("x: int = numbers[1]"), printed)
    assert(printed.contains("primes: list[int] = [2, 3, 5]"), printed)
    assert(printed.contains("print(primes[2] + len(numbers))"), printed)
    assertEquals(arrays.toBeExpression.programExecution.stdout, "8\n")
  }

  test("Java prints lists as java.util lists, arrays included") {
    val printed = arrays.toBeExpression.toJavaCode
    assert(printed.startsWith("import java.util.ArrayList;"), printed)
    assert(printed.contains("List<Integer> numbers = new ArrayList<>(Collections.nCopies(3, 0));"), printed)
    assert(printed.contains("numbers.set(0, 1);"), printed)
    assert(printed.contains("int x = numbers.get(1);"), printed)
    assert(printed.contains("List<Integer> primes = new ArrayList<>(List.of(2, 3, 5));"), printed)
    assert(printed.contains("primes.get(2) + numbers.size()"), printed)
  }

  test("a list survives Java -> Python -> Java and runs alike in every step") {
    val viaPython = python(arrays.toPythonCode)
    val back = ProgrammingState.fromRaw(viaPython.toJavaCode, Java)
    assertEquals(back.toBeExpression.toJavaCode, arrays.toBeExpression.toJavaCode)
    assertEquals(viaPython.toBeExpression.programExecution.stdout, "8\n")
    assertEquals(back.toBeExpression.programExecution.stdout, "8\n")
  }

  test("Python lists: literals, appending, length and replacement round-trip through Java") {
    val source = python(
      """items = [1, 2]
        |items.append(3)
        |items[0] = 7
        |print(len(items))
        |print(items[0])
        |print(items)
        |""".stripMargin)
    val printed = source.toJavaCode
    // A Python global is a static field in Java.
    assert(printed.contains("static List<Integer> items;"), printed)
    assert(printed.contains("items = new ArrayList<>(List.of(1, 2));"), printed)
    assert(printed.contains("items.add(3);"), printed)
    assert(printed.contains("items.set(0, 7);"), printed)
    // The converted Java's Main is global code again, read raw as well.
    val back = python(source.toJavaStructured.toPythonCode)
    assertEquals(back.toBeExpression.toPythonCode, source.toBeExpression.toPythonCode)
    val raw = ProgrammingState.fromRaw(printed, Java).toBeExpression
    assert(raw.toPythonCode.contains("items.append(3)") && !raw.toPythonCode.contains("Main.items"), raw.toPythonCode)
    assertEquals(raw.programExecution.stdout, "3\n7\n[7, 2, 3]\n")
    assertEquals(source.toBeExpression.programExecution.stdout, "3\n7\n[7, 2, 3]\n")
  }

  test("lists are objects: several coexist, an assignment shares one, and functions change the list they are given") {
    val result = python(
      """def fill(target: list[int], value: int):
        |    target[0] = value
        |
        |first = [0] * 2
        |second = [0] * 2
        |alias = first
        |fill(alias, 5)
        |second.append(9)
        |print(first, second, alias)
        |""".stripMargin).toBeExpression.programExecution
    assert(result.completed, result.status.toString)
    assertEquals(result.stdout, "[5, 0] [0, 0, 9] [5, 0]\n")
  }

  test("an index outside the list stops the run") {
    val result = python("items = [1]\nprint(\"before\")\nprint(items[3])\n").toBeExpression.programExecution
    assert(!result.completed)
    assertEquals(result.stdout, "before\n")
  }

  test("indexing a value that is not known to be a list stays unsupported") {
    val state = python("def first(values):\n    return values[0]\n")
    assert(state.toBeExpression.expression.subtree.exists(_.isInstanceOf[it.evadid.vm.code.errors.BeExpressionUnsupported]))
  }

  test("negative Python indices count from the end: xs[-1] is xs.get(xs.size() - 1) in Java") {
    val state = python("items = [1, 2]\nprint(items[-1])\nitems[-2] = 3\nprint(items)\n")
    val java = state.toBeExpression.toJavaCode
    assert(java.contains("System.out.println(items.get(items.size() - 1));"), java)
    assert(java.contains("items.set(items.size() - 2, 3);"), java)
    assert(state.toBeExpression.toPythonCode.contains("print(items[len(items) - 1])"), state.toBeExpression.toPythonCode)
    assertEquals(state.toBeExpression.programExecution.stdout, "2\n[3, 2]\n")
  }
}
