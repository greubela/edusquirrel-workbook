package it.evadid.vm.code.errors

import it.evadid.vm.conversion.ProgrammingStateConverter

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.Cpp
import it.evadid.vm.state.ProgrammingState

class ProgrammingConversionExceptionSpec extends FunSuite {
  test("parser failures and java diagnostics report a 1-based position") {
    val java = ProgrammingStateConverter.source("}", Java).unreadable.headOption.getOrElse(fail("expected a java parse failure"))
    assertEquals((java.startLine, java.start), (1, 0))
    assert(ProgrammingState.fromRaw("}", Java).toBeExpression
      .expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]))
    val diagnostic = ProgrammingStateConverter.source(
        "public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(;\n  }\n}\n", Java)
      .unreadable.headOption.getOrElse(fail("expected an unreadable Java statement"))
    assert(diagnostic.startLine >= 3)
  }

  test("unknown conversion targets return structured diagnostics") {
    // Routing for Snap / Python / Java only; see ProgrammingLanguageConversionSpec.
    assert(ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)", Python), Cpp).messages.nonEmpty)
  }

  test("a comment Snap has no block to show on is dropped with a notice rather than failing") {
    val result = ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("from turtle import *\n\nforward(1)\n# keep", Python), SnapLanguage)
    assert(result.toOption.nonEmpty, result.messages)
    assert(result.notices.exists(_.text.contains("comment")), result.notices)
    assert(!result.losesFunctionality)
  }
}
