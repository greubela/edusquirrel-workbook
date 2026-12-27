package it.evadid.vm.execution

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

class InterpreterValuesSpec extends FunSuite {
  private def run(source: String) = ProgrammingState.fromRaw(source, Python).toBeExpression.startupRun

  test("text concatenation and equality preserve values rather than coercing them to numbers") {
    val result = run(
      """print("hello" + " world")
        |print("a" == "a")
        |print("a" == "b")
        |print("a" != "b")
        |print("a" != "a")
        |""".stripMargin)
    assert(result.completed, result.status.toString)
    assertEquals(result.stdout, "hello world\nTrue\nFalse\nTrue\nFalse\n")
  }

  test("boolean conversion and numeric intrinsics compute both truth values and negative integers") {
    val result = run(
      """print(bool(0))
        |print(bool(1))
        |print(bool(""))
        |print(bool("text"))
        |print(int(-3.8))
        |print(int(3.8))
        |print(abs(-4))
        |print(min(min(3, -2), 5))
        |print(max(max(3, -2), 5))
        |""".stripMargin)
    assert(result.completed, result.status.toString)
    assertEquals(result.stdout, "False\nTrue\nFalse\nTrue\n-3\n3\n4\n-2\n5\n")
  }

  test("floor division and remainder agree for positive and negative divisors") {
    val result = run(
      """print(7 // 3)
        |print(-7 // 3)
        |print(7 // -3)
        |print(-7 // -3)
        |print(6 // -3)
        |print(7 % 3)
        |print(-7 % 3)
        |print(7 % -3)
        |print(-7 % -3)
        |print(6 % -3)
        |""".stripMargin)
    assert(result.completed, result.status.toString)
    assertEquals(result.stdout, "2\n-3\n-3\n2\n-2\n1\n2\n-2\n-1\n0\n")
  }

  test("invalid arithmetic yields a failed execution after retaining earlier output") {
    Seq("1 / 0", "1 % 0", "1 // 0", "\"abc\" - 1").foreach { expression =>
      val result = run(s"print(\"before\")\nprint($expression)\nprint(\"after\")\n")
      assert(!result.completed, expression)
      assertEquals(result.stdout, "before\n", expression)
      assert(!result.stdout.contains("after"))
    }
  }
}
