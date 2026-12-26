package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.Severity
import it.evadid.vm.diagnostics.DiagnosticPlaces.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.conversion.layer.SourceIdentity
import it.evadid.vm.state.*
import munit.FunSuite

class BoundSourceOriginsSpec extends FunSuite {
  test("identical Java placeholders bind to separate syntax occurrences") {
    val text = "class Main { static void main(String[] args) {\n Turtle.forward(Math.ceil(16));\n Turtle.forward(Math.ceil(16));\n} }"
    val parsed = ReadText.java(text).orThrow
    val placeholders = parsed.program.expression.subtree.collect { case value: BeSourcePlaceholder => value }
    val spans = placeholders.flatMap(value => parsed.sourceOrigins.get(SourceIdentity[BeExpression](value)))
    assertEquals(spans.map(_.span.startLine).distinct.sorted, Seq(2, 3))
  }

  test("a Python class after module code reports its rejection at its location in the source") {
    val state = ProgrammingState.fromRaw("values = \"abc\"\nx = values[0]\nclass Box:\n    def f(self):\n        return \"abc\"[0:1]\n", Python)
    val text = state.toPythonCode
    val failures = ProgrammingStateConverter.convertToLanguage(state, Java).messages.filter(_.severity == Severity.Error)
    val failure = failures.headOption.getOrElse(fail(ProgrammingStateConverter.convertToLanguage(state, Java).messages.toString))
    assertEquals(failure.range(text).take(2), (5, 16))
    assertEquals(failure.location.map(_.span.text(text)), Some("\"abc\"[0:1]"))
  }

  test("nested class hoisting maps tabs and CRLF to the hoisted body") {
    val state = ProgrammingState.fromRaw("def outer():\r\n\tclass Box:\r\n\t\tdef f(self):\r\n\t\t\treturn \"abc\"[0:1]\r\n", Python)
    val text = state.toPythonCode
    val failure = ProgrammingStateConverter.convertToLanguage(state, Java).messages.filter(_.severity == Severity.Error).head
    assertEquals(failure.startLine, text.linesIterator.indexWhere(_.contains("return \"abc\"[0:1]")) + 1)
    assertEquals(failure.location.map(_.span.text(text)), Some("\"abc\"[0:1]"))
  }

}
