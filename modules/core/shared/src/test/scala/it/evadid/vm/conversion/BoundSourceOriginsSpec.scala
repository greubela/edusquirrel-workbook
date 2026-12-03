package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.code.errors.BeSourcePlaceholder
import it.evadid.vm.parsing.source.{SourceIdentity, SourceParsing}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

class BoundSourceOriginsSpec extends FunSuite {
  test("identical Java placeholders bind to separate syntax occurrences") {
    val text = "class Main { static void main(String[] args) {\n Turtle.forward(Math.ceil(16));\n Turtle.forward(Math.ceil(16));\n} }"
    val parsed = SourceParsing.parse(text, SourceLanguage.Java).parsed().toOption.get
    val placeholders = parsed.expression.expression.subtree.collect { case value: BeSourcePlaceholder => value }
    val spans = placeholders.flatMap(value => parsed.sourceOrigins.get(SourceIdentity[it.evadid.vm.code.abstractions.BeExpression](value)))
    assertEquals(spans.map(_.startLine).distinct.sorted, Seq(2, 3))
  }

  test("a Python class after module code reports its rejection at its location in the source") {
    val state = ProgrammingState.fromRaw("values = \"abc\"\nx = values[0]\nclass Box:\n    def f(self):\n        return \"abc\"[0:1]\n", Python)
    val text = state.toPythonCode
    val failures = state.convertToLanguage(Java).conversionInfo.flatMap(_.sourceError)
    val failure = failures.headOption.getOrElse(fail(state.convertToLanguage(Java).conversionInfo.toString))
    assertEquals((failure.line, failure.column), (Some(5), Some(16)))
    assertEquals(failure.span.map(_.text(text)), Some("\"abc\"[0:1]"))
  }

  test("nested class hoisting maps tabs and CRLF to the hoisted body") {
    val state = ProgrammingState.fromRaw("def outer():\r\n\tclass Box:\r\n\t\tdef f(self):\r\n\t\t\treturn \"abc\"[0:1]\r\n", Python)
    val text = state.toPythonCode
    val failure = state.convertToLanguage(Java).conversionInfo.flatMap(_.sourceError).head
    assertEquals(failure.line, Some(text.linesIterator.indexWhere(_.contains("return \"abc\"[0:1]")) + 1))
    assertEquals(failure.span.map(_.text(text)), Some("\"abc\"[0:1]"))
  }

}
