package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.NumberPrintingSpec.*
import it.evadid.vm.test.CPythonRuntime
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files

/** CPython and Java print what [[NumberPrintingSpec]] expects of the shared runtime, also for each other's programs. */
class NumberPrintingExecutionSpec extends FunSuite {
  /** What `command` prints running a file named `name` holding `code`. */
  private def run(name: String, code: String, command: String*): String = {
    val directory = Files.createTempDirectory("number-printing")
    val file = directory.resolve(name)
    try {
      Files.writeString(file, code)
      val process = new ProcessBuilder((command :+ file.toString) *).redirectError(ProcessBuilder.Redirect.DISCARD).start()
      val output = new String(process.getInputStream.readAllBytes(), UTF_8)
      assertEquals(process.waitFor(), 0, s"$output\n$code")
      output
    } finally {
      Files.deleteIfExists(file)
      Files.deleteIfExists(directory)
    }
  }

  private def java(code: String): String = run("Main.java", code, "java")

  private def cpython(code: String): String = {
    assume(CPythonRuntime.available, "python3 is not installed")
    run("program.py", code, "python3", "-I")
  }

  test("Python: CPython prints whole floats with a decimal point") {
    assertEquals(cpython(pythonText), pythonOutput)
  }

  test("Python: CPython prints booleans as True and False") {
    assertEquals(cpython(booleanText), booleanOutput)
  }

  test("Python printed as Java prints what CPython prints") {
    assertEquals(java(ProgrammingState.fromRaw(pythonText, Python).toBeExpression.toJavaCode), pythonOutput)
  }

  test("Java prints whole doubles with a decimal point") {
    assertEquals(java(javaText), javaOutput)
  }

  test("Java printed as Python prints what Java prints in CPython") {
    assertEquals(cpython(ProgrammingState.fromRaw(javaText, Java).toBeExpression.toPythonCode), javaOutput)
  }
}
