package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

/** Printed set and dictionary programs compile and run in Java and CPython with the results of the shared runtime. */
class SetDictExecutionSpec extends FunSuite {
  private val source = ProgrammingState.fromRaw(
    """seen = {3, 1}
      |seen.add(2)
      |seen.add(3)
      |seen.discard(1)
      |seen.remove(7)
      |size = len(seen)
      |has = 2 in seen
      |ages = {"ada": 36, "bob": 20}
      |ages["cy"] = 7
      |ages.pop("ada", None)
      |total = ages["bob"] + ages.get("zed", 5) + len(ages)
      |known = "cy" in ages
      |missing = "ada" not in ages
      |keys = list(ages.keys())
      |key_count = len(keys)
      |""".stripMargin, Python).toBeExpression

  private val names = Seq("size", "has", "total", "known", "missing", "key_count")

  test("the shared runtime computes the results") {
    val printed = ProgrammingState.fromRaw(source.toPythonCode + names.map(name => s"print($name)").mkString("\n", "\n", "\n"), Python)
    assertEquals(printed.toBeExpression.startupRun.stdout, "2\nTrue\n27\nTrue\nTrue\n2\n")
  }

  test("printed Java compiles and computes the same results") {
    JavaTestRuntime.compileAndRun(source.toJavaCode) { loader =>
      val values = names.map(name => {
        // Java names the variables in camel case; the sum is a number (`double`).
        val field = loader.loadClass("Main").getDeclaredField(if name == "key_count" then "keyCount" else name)
        field.setAccessible(true)
        field.get(null).toString
      })
      assertEquals(values, Seq("2", "true", "27", "true", "true", "2"))
    }
  }

  test("Java read and printed again compiles, with typed items") {
    val java = ProgrammingState.fromRaw(
      """import java.util.*;
        |
        |class Main {
        |    static Map<Integer, Double> squares = new HashMap<>(Map.of(1, 1.0, 2, 4.0));
        |    static Set<Double> seen = Set.of(1.5);
        |    static double sum;
        |    public static void main(String[] args) {
        |        Set<Double> copy = new HashSet<>(List.of(2.5, 2.5));
        |        copy.add(3.0);
        |        List<Double> values = new ArrayList<>(squares.values());
        |        sum = squares.get(2) + copy.size() + values.size() + squares.getOrDefault(12, 0.5);
        |    }
        |}""".stripMargin, Java).toBeExpression
    JavaTestRuntime.compileAndRun(java.toJavaCode) { loader =>
      val field = loader.loadClass("Main").getDeclaredField("sum")
      field.setAccessible(true)
      assertEquals(field.getDouble(null), 4.0 + 2 + 2 + 0.5)
    }
  }

  test("more than ten entries print with Map.ofEntries, which compiles") {
    val entries = (1 to 11).map(index => s"$index: ${index * index}").mkString(", ")
    val state = ProgrammingState.fromRaw(s"squares = {$entries}\nlast = squares[11]\n", Python).toBeExpression
    JavaTestRuntime.compileAndRun(state.toJavaCode) { loader =>
      val field = loader.loadClass("Main").getDeclaredField("last")
      field.setAccessible(true)
      assertEquals(field.get(null).toString, "121")
    }
  }

  /** What CPython prints running `code`. */
  private def cpython(code: String): String = {
    val script = Files.createTempFile("set-dict-program", ".py")
    try {
      Files.writeString(script, code)
      val process = new ProcessBuilder("python3", "-I", script.toString).redirectErrorStream(true).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, output)
      output
    } finally Files.deleteIfExists(script)
  }

  test("printed Python runs in CPython with the same results") {
    assume(CPythonRuntime.available, "python3 is not installed")
    assertEquals(cpython(source.toPythonCode + names.map(name => s"print($name)").mkString("\n", "\n", "\n")), "2\nTrue\n27\nTrue\nTrue\n2\n")
  }

  // Loops over collections, copies of computed collections, `del d[k]` and negative indices.
  private val loops = ProgrammingState.fromRaw(
    """items = [3, 1, 2]
      |total = 0
      |for item in items:
      |    total = total + item
      |seen = {5, 6}
      |for s in seen:
      |    total = total + s
      |ages = {"ada": 36, "bob": 20}
      |age_total = 0
      |for key in ages:
      |    age_total = age_total + ages[key]
      |copy = dict(ages)
      |copy["cy"] = 1
      |del copy["ada"]
      |ordered = list(seen)
      |unique = set(items)
      |last = items[-1]
      |count = len(copy) + len(ordered) + len(unique)
      |""".stripMargin, Python).toBeExpression

  private val loopNames = Seq("total", "item", "age_total", "last", "count")

  test("loops, copies, del and negative indices: the shared runtime, printed Java and CPython agree") {
    val printed = ProgrammingState.fromRaw(loops.toPythonCode + loopNames.map(name => s"print($name)").mkString("\n", "\n", "\n"), Python)
    assertEquals(printed.toBeExpression.startupRun.stdout, "17\n2\n56\n2\n7\n")
    JavaTestRuntime.compileAndRun(loops.toJavaCode) { loader =>
      val values = loopNames.map { name =>
        val field = loader.loadClass("Main").getDeclaredField(if name == "age_total" then "ageTotal" else name)
        field.setAccessible(true)
        field.get(null).toString
      }
      assertEquals(values, Seq("17", "2", "56", "2", "7"))
    }
    assume(CPythonRuntime.available, "python3 is not installed")
    assertEquals(cpython(loops.toPythonCode + loopNames.map(name => s"print($name)").mkString("\n", "\n", "\n")), "17\n2\n56\n2\n7\n")
  }

  test("Java for-each loops and copies read, printed again, compile and run") {
    val java = ProgrammingState.fromRaw(
      """import java.util.*;
        |
        |class Main {
        |    static double sum;
        |    public static void main(String[] args) {
        |        Map<Integer, Double> squares = new HashMap<>(Map.of(1, 1.0, 2, 4.0));
        |        for (int key : squares.keySet()) {
        |            sum = sum + key + squares.get(key);
        |        }
        |        List<Double> values = new ArrayList<>(squares.values());
        |        Set<Double> unique = new HashSet<>(values);
        |        for (double value : unique) {
        |            sum = sum + value;
        |        }
        |        Map<Integer, Double> copy = new HashMap<>(squares);
        |        copy.remove(1);
        |        sum = sum + copy.size() + new ArrayList<>(unique).size();
        |    }
        |}""".stripMargin, Java).toBeExpression
    JavaTestRuntime.compileAndRun(java.toJavaCode) { loader =>
      val field = loader.loadClass("Main").getDeclaredField("sum")
      field.setAccessible(true)
      assertEquals(field.getDouble(null), 1 + 1.0 + 2 + 4.0 + 1.0 + 4.0 + 1 + 2)
    }
  }

  // Set algebra: new sets and in-place changes (`alias` sees them), and containment.
  private val algebra = ProgrammingState.fromRaw(
    """a = {1, 2, 3}
      |b = {3, 4}
      |alias = a
      |either = a | b
      |both = a & b
      |only = a.difference(b)
      |covers = a >= both
      |inside = both <= b
      |a |= {7}
      |a -= {1}
      |b.intersection_update([4])
      |count = len(either) * 100 + len(both) * 10 + len(only)
      |changed = len(alias) * 10 + len(b)
      |""".stripMargin, Python).toBeExpression

  private val algebraNames = Seq("count", "changed", "covers", "inside")

  test("set algebra: the shared runtime, printed Java and CPython agree") {
    val printed = ProgrammingState.fromRaw(algebra.toPythonCode + algebraNames.map(name => s"print($name)").mkString("\n", "\n", "\n"), Python)
    assertEquals(printed.toBeExpression.startupRun.stdout, "412\n31\nTrue\nTrue\n")
    JavaTestRuntime.compileAndRun(algebra.toJavaCode) { loader =>
      val values = algebraNames.map { name =>
        val field = loader.loadClass("Main").getDeclaredField(name)
        field.setAccessible(true)
        field.get(null).toString
      }
      assertEquals(values, Seq("412", "31", "true", "true"))
    }
    assume(CPythonRuntime.available, "python3 is not installed")
    assertEquals(cpython(algebra.toPythonCode + algebraNames.map(name => s"print($name)").mkString("\n", "\n", "\n")), "412\n31\nTrue\nTrue\n")
  }
}
