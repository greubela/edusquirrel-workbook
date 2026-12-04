package it.evadid.vm.code.errors

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.SourceKind

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage.Cpp
import it.evadid.workbook.interactions.programming.state.ProgrammingState

class ProgrammingConversionErrorSpec extends FunSuite {
  test("parser failures and java diagnostics report a 1-based position") {
    assertEquals(ProgrammingConversionLocation.lineColumn("a\nbc", 2), (2, 1))
    assertEquals(ProgrammingConversionLocation.inTrimmed("\nclass X", "class X", 0), (2, 1))
    val java = ProgrammingStateConverter.source("}", Java).unreadable.headOption.getOrElse(fail("expected a java parse failure"))
    assertEquals(ProgrammingConversionLocation.lineColumn("}", java.start), (1, 1))
    assert(ProgrammingStateConverter.toBeExpression(ProgrammingStateConverter.readText("}", SourceKind.JavaCompilationUnit)).orThrow
      .expression.subtree.exists(_.isInstanceOf[BeExpressionUnparsable]))
    // The simple Python grammar recovers many broken inputs as statements. A fastparse failure still
    // carries the same 1-based position as the Java parser, computed on the trimmed source.
    assertEquals(ProgrammingConversionLocation.inTrimmed("\n(\n(", "(\n(", 1), (2, 2))
    val diagnostic = ProgrammingStateConverter.source(
      "public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(;\n  }\n}\n", Java)
      .unreadable.headOption.getOrElse(fail("expected an unreadable Java statement"))
    assert(diagnostic.startLine >= 3)
  }

  test("unknown conversion targets return structured diagnostics") {
    // Routing for Snap / Python / Java only; see ProgrammingLanguageConversionSpec.
    assert(ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("forward(1)", Python), Cpp).messages.nonEmpty)
  }

  test("Snap has no comment statements, so comments are dropped with a notice rather than failing") {
    val result = ProgrammingStateConverter.convertToLanguage(ProgrammingState.fromRaw("# keep\nforward(1)", Python), SnapLanguage)
    assert(result.toOption.nonEmpty, result.messages)
    assert(result.messages.exists(_.text.contains("comments")), result.messages)
    assert(!result.losesFunctionality)
  }
}
