package it.evadid.vm.conversion

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.unittest.CPythonRuntime
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

/** Bitwise operators: the shared runtime, the printed Java (`int`) and CPython compute the same values within `int`'s range. */
class BitwiseExecutionSpec extends FunSuite {
  private val source = ProgrammingState.fromRaw(
    """a = 12
      |b = 10
      |n = -7
      |both = a & b
      |either = a | b
      |other = a ^ b
      |flipped = ~a
      |left = a << 3
      |right = n >> 1
      |masked = n & 255
      |big = 1 << 30
      |""".stripMargin, Python).toBeExpression

  private val names = Seq("both", "either", "other", "flipped", "left", "right", "masked", "big")
  private val expected = Seq("8", "14", "6", "-13", "96", "-4", "249", "1073741824")

  private def printing = source.toPythonCode + names.map(name => s"print($name)").mkString("\n", "\n", "\n")

  test("the shared runtime computes the results") {
    assertEquals(ProgrammingState.fromRaw(printing, Python).toBeExpression.startupRun.stdout, expected.mkString("", "\n", "\n"))
  }

  test("printed Java compiles and computes the same results") {
    JavaTestRuntime.compileAndRun(source.toJavaCode) { loader =>
      assertEquals(names.map { name =>
        val field = loader.loadClass("Main").getDeclaredField(name)
        field.setAccessible(true)
        field.get(null).toString
      }, expected)
    }
  }

  test("printed Python runs in CPython with the same results") {
    assume(CPythonRuntime.available, "python3 is not installed")
    val script = Files.createTempFile("bitwise-program", ".py")
    try {
      Files.writeString(script, printing)
      val process = new ProcessBuilder("python3", "-I", script.toString).redirectErrorStream(true).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, output)
      assertEquals(output, expected.mkString("", "\n", "\n"))
    } finally Files.deleteIfExists(script)
  }
}
