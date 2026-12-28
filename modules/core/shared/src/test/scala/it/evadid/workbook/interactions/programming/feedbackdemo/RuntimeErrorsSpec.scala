package it.evadid.workbook.interactions.programming.feedbackdemo

import it.evadid.vm.diagnostics.{DiagnosticKind, Severity}
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

final class RuntimeErrorsSpec extends FunSuite {
  private val code = "def f(x):\n    return 1 / x\n\nprint(f(0))\n"
  /** The program runs as written, under its module's name. */
  private val file = ProgrammingStateTextBased.readModule(code, Python).module.id.name
  private def frame(line: Int, file: String = file) = s"""  File "$file", line $line, in f"""

  test("a traceback is an error at the last line of the program it names, with the exception as message") {
    val traceback = Seq("Traceback (most recent call last):", frame(4), frame(2), """  File "<harness>", line 9, in run""",
      "ZeroDivisionError: division by zero").mkString("\n")
    val found = RuntimeErrors.of(traceback, code).get
    assertEquals((found.kind, found.severity, found.text), (DiagnosticKind.RuntimeError, Severity.Error, "ZeroDivisionError: division by zero"))
    val span = found.location.get.span
    assertEquals((span.startLine, span.endLine, span.text(code)), (2, 2, "return 1 / x"))
  }

  test("of a chained traceback the last exception counts; no frame of the program, or one past its end, gives none") {
    val chained = Seq("Traceback (most recent call last):", frame(2), "ValueError: first", "",
      "During handling of the above exception, another exception occurred:", "",
      "Traceback (most recent call last):", frame(4), "KeyError: 'x'").mkString("\n")
    assertEquals(RuntimeErrors.of(chained, code).flatMap(_.location).map(_.span.startLine), Some(4))
    assertEquals(RuntimeErrors.of(Seq("Traceback (most recent call last):", frame(2, "<harness>"), "ValueError").mkString("\n"), code), None)
    assertEquals(RuntimeErrors.of(Seq("Traceback (most recent call last):", frame(40), "ValueError").mkString("\n"), code), None)
    assertEquals(RuntimeErrors.of("Assertion failed", code), None)
  }
}
