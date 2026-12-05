package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.test.CPythonRuntime
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

/** Java's static field values that call methods of their class run in CPython, as Java runs as Python in Pyodide. */
class StaticInitializerPythonSpec extends FunSuite {
  override def munitIgnore: Boolean = !CPythonRuntime.available

  private def run(python: String): String = {
    val process = new ProcessBuilder("python3", "-I", "-c", python).redirectErrorStream(true).start()
    val output = new String(process.getInputStream.readAllBytes(), UTF_8)
    assertEquals(process.waitFor(), 0, s"$output\n$python")
    output
  }

  test("static fields whose values call methods of their class get them in Java's order") {
    val java = ProgrammingState.fromRaw(
      """class Main {
        |    static double seed = 10.0;
        |    static double first = nextLength();
        |    static double third = 1;
        |    static double second = nextLength() + third;
        |
        |    static double nextLength() {
        |        seed += 15.0;
        |        return seed;
        |    }
        |
        |    public static void main(String[] args) {
        |        System.out.println(first);
        |        System.out.println(second);
        |    }
        |}""".stripMargin, Java)
    val python = ProgrammingStateConverter.convertToLanguage(java.toBeExpression, Python).toOption.getOrElse(fail("no Python form")).toString
    assertEquals(run(python), "25.0\n41.0\n")
  }
}
