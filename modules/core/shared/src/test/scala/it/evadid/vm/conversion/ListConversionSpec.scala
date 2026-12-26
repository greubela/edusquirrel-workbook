package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.PipelineDiagnosticKind
import it.evadid.vm.state.ProgrammingState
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
    assertEquals(python(printed).toBeExpression.programExecution.stdout, "8\n", "the printed Python runs alike")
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

  test("a Python list is a static field in Java, which reads back as the program's variable") {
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
    // The converted Java's Main is global code again, read raw as well.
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

  test("array brackets after a name declare an array: locals, fields and parameters read as with T[] name") {
    val cStyle = java("boolean flags[] = new boolean[2];\nint a[] = {1, 2};\nflags[1] = a[0] == 1;\nSystem.out.println(sum(a) + total[0]);",
      "static int total[] = {4};\nstatic int sum(int xs[]) { return xs[0] + xs[1]; }")
    val canonical = java("boolean[] flags = new boolean[2];\nint[] a = {1, 2};\nflags[1] = a[0] == 1;\nSystem.out.println(sum(a) + total[0]);",
      "static int[] total = {4};\nstatic int sum(int[] xs) { return xs[0] + xs[1]; }")
    assertEquals(cStyle.toBeExpression.toJavaCode, canonical.toBeExpression.toJavaCode)
    assertEquals(cStyle.toBeExpression.programExecution.stdout, "7\n")
  }

  test("the sieve of Eratosthenes with boolean prime[] reads with only its redeclared p as a warning; its notices are the relevant patterns") {
    // As written, with the counter p redeclaring the local p, which javac rejects (SieveExecutionSpec compiles it renamed).
    val sieve = ProgrammingState.fromRaw(
      """class Main {
        |    public static void main(String[] args) {
        |        int n = 30;
        |        int p = n + 1;
        |        boolean prime[] = new boolean[p];
        |        for(int i=0;i<=n;i++)
        |            prime[i] = true;
        |
        |        for(int p = 2; p*p <=n; p++)
        |        {
        |            // If prime[p] is not changed, then it is a prime
        |            if(prime[p] == true)
        |            {
        |                // Update all multiples of p
        |                for(int i = p*p; i <= n; i += p)
        |                    prime[i] = false;
        |            }
        |        }
        |        for(int i = 2; i <= n; i++)
        |            if(prime[i])
        |                System.out.println(i);
        |    }
        |}
        |""".stripMargin, Java, KnownDependencies.libraries)
    assertEquals(ProgramAnalysis.of(sieve).diagnostics.map(warning => (warning.kind, warning.subject, warning.startLine)),
      Seq((DiagnosticKind.Redeclared, "p", 9)))
    val notices = ProgrammingStateConverter.conversionAnalysis(sieve, Seq(Python)).reading.collect {
      case ConversionChange(_, _, PipelineDiagnosticKind.AppliedPattern(pattern, true), _, _, Some(at)) =>
        pattern.value -> at.span.startLine
    }
    assertEquals(notices, Vector("java-array-brackets-after-name" -> 5, "java-increment" -> 6, "java-increment" -> 9,
      "java-compound-assignment" -> 15, "java-increment" -> 19, "java-non-counting-for-to-while" -> 9, "java-non-counting-for-to-while" -> 15))
    assertEquals(sieve.toBeExpression.programExecution.stdout, Seq(2, 3, 5, 7, 11, 13, 17, 19, 23, 29).mkString("", "\n", "\n"))
  }

  test("an index outside the list stops the run") {
    val result = python("items = [1]\nprint(\"before\")\nprint(items[3])\n").toBeExpression.programExecution
    assert(!result.completed)
    assertEquals(result.stdout, "before\n")
  }

  test("indexing a value that is not known to be a list stays unsupported") {
    val state = python("def first(values):\n    return values[0]\n")
    assert(state.toBeExpression.expression.subtree.exists(_.isInstanceOf[BeExpressionUnsupported]))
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
