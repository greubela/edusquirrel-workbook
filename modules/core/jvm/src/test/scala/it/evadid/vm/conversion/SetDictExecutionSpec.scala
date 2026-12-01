package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.test.CPythonRuntime
import it.evadid.workbook.interactions.programming.state.ProgrammingState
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
    assertEquals(printed.toBeExpression.programExecution.stdout, "2\n1\n27\n1\n1\n2\n")
  }

  test("printed Java compiles and computes the same results") {
    JavaTestRuntime.compileAndRun(source.toJavaCode) { loader =>
      val values = names.map(name => {
        // Java names the variables in camel case; the sum is a number (`double`).
        val field = loader.loadClass("Main").getDeclaredField(if name == "key_count" then "keyCount" else name)
        field.setAccessible(true)
        field.get(null).toString
      })
      assertEquals(values, Seq("2", "true", "27.0", "true", "true", "2"))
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

  test("printed Python runs in CPython with the same results") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val script = Files.createTempFile("set-dict-program", ".py")
    try {
      Files.writeString(script, source.toPythonCode + names.map(name => s"print($name)").mkString("\n", "\n", "\n"))
      val process = new ProcessBuilder("python3", "-I", script.toString).redirectErrorStream(true).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, output)
      assertEquals(output, "2\nTrue\n27\nTrue\nTrue\n2\n")
    } finally Files.deleteIfExists(script)
  }
}
