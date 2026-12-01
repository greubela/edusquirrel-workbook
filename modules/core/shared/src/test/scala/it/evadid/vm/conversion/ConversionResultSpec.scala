package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.code.errors.ProgrammingConversionKind
import it.evadid.util.logging.LoggingLevel
import munit.FunSuite

class ConversionResultSpec extends FunSuite {
  test("conversion failures retain diagnostic categories and positions as values") {
    val result = ProgrammingState.fromRaw("class Main {\n public static void main(String[] args) {\n forward(;\n }\n}", Java).convertToLanguage(Python)
    assertEquals(result.finalState, None)
    assert(result.hasLostFunctionality)
    val error = result.conversionInfo.head
    assertEquals(error.warningLevel, LoggingLevel.ERROR)
    assertEquals(error.sourceError.get.kind, ProgrammingConversionKind.Unparsable)
    assert(error.sourceError.get.line.nonEmpty)
  }

  test("the first duplicate class wins when raw source becomes a structured state") {
    val source = ProgrammingState.fromRaw("class Counter:\n    value: float = 1\nclass Counter:\n    value: float = 2\n", Python)
    val target = source.convertToLanguage(Python).finalState.get.asInstanceOf[ProgrammingStatePythonStructured]
    assertEquals(target.definedClasses.size, 1)
    assert(target.toString.contains("= 1"), target)
    assert(!target.toString.contains("= 2"), target)
  }

  test("nested classes are hoisted and calls still bind to them") {
    val source = ProgrammingState.fromRaw("def build() -> Inner:\n    class Inner:\n        def read(self) -> float:\n            return 3\n    return Inner()\ninstance = build()\nresult = instance.read()\n", Python)
    val normalized = source.toBeExpression.toPythonStructured
    assert(normalized.toPythonCode.startsWith("class Inner:"), normalized.toPythonCode)
    assert(normalized.toPythonCode.contains("return Inner()"), normalized.toPythonCode)
    assertEquals(normalized.toJavaStructured.toPythonStructured, normalized)
  }

  test("class signatures are available before any class body is bound") {
    val source = ProgrammingState.fromRaw("class Factory:\n    @staticmethod\n    def make() -> Item:\n        return Item(3)\nclass Item:\n    def __init__(self, value: float):\n        self.value = value\nitem = Factory.make()\n", Python)
    val normalized = source.toBeExpression.toPythonStructured
    assertEquals(normalized.toJavaStructured.toPythonStructured, normalized)
  }
  test("Java Main preserves initialization order relative to other module statements") {
    val source = ProgrammingState.fromRaw("x = 1\nforward(x)\nx = 5\ny = x + 1\nforward(y)\n", Python)
    val java = source.convertToLanguage(Java).finalState.get
    val expected = source.toBeExpression.turtleCommandExecutionInfo.completedCommands
    assertEquals(java.toBeExpression.turtleCommandExecutionInfo.completedCommands, expected)
    assertEquals(java.toPythonStructured.toBeExpression.turtleCommandExecutionInfo.completedCommands, expected)
  }

  test("module helpers observe global assignments in source order") {
    val source = ProgrammingState.fromRaw("x = 1\ndef report():\n    forward(x)\nx = 6\nreport()\n", Python)
    val java = source.convertToLanguage(Java).finalState.get
    assertEquals(java.toBeExpression.turtleCommandExecutionInfo.completedCommands,
      source.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }

  test("Java's fixed-width integers are reported as a warning rather than silently hidden") {
    val source = ProgrammingState.fromRaw("class Main { static int value = 5 / 2; public static void main(String[] args) {} }", Java)
    val result = source.convertToLanguage(Python)
    assert(result.finalState.nonEmpty)
    assert(!result.hasLostFunctionality, "whole numbers stay whole: only their overflow differs")
    assert(result.conversionInfo.exists(_.warningMsg.contains("integer")))
    assert(!source.convertToLanguage(Java).conversionInfo.exists(_.warningMsg.contains("integer")))
  }

}
