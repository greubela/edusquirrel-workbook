package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures.snapOf
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.state.*

import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.BeDataType
import munit.FunSuite

class PythonTypeHintConversionSpec extends FunSuite {
  private def converted(source: String): ProgrammingState =
    ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toBeExpression.toPythonState

  /** Three successive conversions, each also restored from storage, reproduce the same Python. */
  private def assertStablePython(state: ProgrammingState): Unit = {
    (1 to 3).foldLeft(state) { (previous, _) =>
      val current = previous.toBeExpression.toPythonState
      assertEquals(current.toPythonCode.trim, state.toPythonCode.trim)
      val restored = ProgrammingState.serializer.deserialize(
        ProgrammingState.serializer.serialize(current.toBeExpression)
      )
      assertEquals(restored.toPythonState.toPythonCode.trim, state.toPythonCode.trim)
      current
    }
    ()
  }

  test("Java declared types take precedence over initializer inference and survive reassignment") {
    val python = ProgrammingState.fromRaw(
      """final double distance = 12;
        |Object value = 1;
        |distance = distance + 5;
        |value = "text";
        |""".stripMargin, Java, KnownDependencies.libraries).toPythonState
    // Loose Java code is a snippet of `main`, so its declarations are typed locals of `main`.
    assert(python.toPythonCode.contains("    distance: float = 12.0\n"), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("    value: Any = 1\n"), clue = python.toPythonCode)
    assert(!python.toPythonCode.contains("global"), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("    distance = distance + 5"), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("    value = \"text\""), clue = python.toPythonCode)
    assertEquals(python.toPythonCode.linesIterator.count(_ == "from typing import Any"), 1)
    assertStablePython(python)
  }

  test("typed parameters and local variables survive nested control flow and Java round trips") {
    val python = converted(
      """def advance(distance: float, enabled: bool) -> None:
        |    remaining: float = distance
        |    if enabled:
        |        while remaining > 0:
        |            remaining = remaining - 1
        |            forward(remaining)
        |advance(3, True)
        |""".stripMargin
    )
    assert(python.toPythonCode.contains("def advance(distance: float, enabled: bool):"), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("remaining: float = distance"), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("remaining = remaining - 1"), clue = python.toPythonCode)
    assertEquals(python.toJavaState.toPythonCode.trim, python.toPythonCode.trim)
    assertStablePython(python)
  }

  test("union hints retain every member and add required imports exactly once") {
    val python = converted(
      """from typing import Any
        |from datetime import date
        |def choose(value: Any | date) -> float | bool:
        |    return True
        |first: Any | date = 1
        |second: date | Any = 2
        |""".stripMargin
    )
    val header = python.toPythonCode.linesIterator.find(_.startsWith("def choose(")).get
    assertEquals(header, "def choose(value: Any|date) -> bool|float:")
    assertEquals(python.toPythonCode.linesIterator.count(_ == "from typing import Any"), 1)
    assertEquals(python.toPythonCode.linesIterator.count(_ == "from datetime import date"), 1)
    assertStablePython(python)
  }

  test("builtin annotations do not introduce imports") {
    val python = converted(
      """def identity(value: str, enabled: bool) -> str:
        |    return value
        |amount: float = 1
        |""".stripMargin
    )
    assert(!python.toPythonCode.contains("import "), clue = python.toPythonCode)
    assertStablePython(python)
  }

  test("annotation-like text in string values does not introduce imports") {
    val python = converted("message: str = \"note: Any | date\"")
    assert(!python.toPythonCode.contains("import "), clue = python.toPythonCode)
    assert(python.toPythonCode.contains("\"note: Any | date\""), clue = python.toPythonCode)
    assertStablePython(python)
  }

  test("multiple uninitialized declarations survive reparsing without metadata comments") {
    val python = ProgrammingState.fromRaw(
      "double distance; boolean enabled; String label; Date day; Object value;", Java, KnownDependencies.libraries).toPythonState
    List("distance: float", "enabled: bool", "label: str", "day: date", "value: Any").foreach { hint =>
      assert(python.toPythonCode.contains(hint), clue = python.toPythonCode)
    }
    assert(python.toPythonCode.linesIterator.contains("from datetime import date"), clue = python.toPythonCode)
    assert(!python.toPythonCode.contains("EvaEntityName"), clue = python.toPythonCode)
    assertStablePython(python)
  }

  test("annotation imports are accepted by Snap but unrelated imports remain unsupported") {
    val python = converted("def line(length):\n    forward(length)\nline(10)")
    assert(snapOf(python.toPythonCode).isRight, clue = python.toPythonCode)
    assert(snapOf("from typing import cast\nforward(10)").isLeft)
    assert(snapOf("import os\nforward(10)").isLeft)
  }

  test("a Java class with an instance method converts to a Python class") {
    val source = ProgrammingState.fromRaw("class Line { void draw() { forward(12); } }", Java, KnownDependencies.libraries)
    assert(source.toPythonCode.contains("def draw(self)"))
    assertEquals(source.toJavaCode, "class Line { void draw() { forward(12); } }")
  }

  test("Python class with two typed methods round trips through Java") {
    val source =
      """class Calculator:
        |    scale: float = 2
        |
        |    def twice(self, value: float) -> float:
        |        result: float = value * 2
        |        return result
        |
        |    def label(self, text: str) -> str:
        |        return text
        |""".stripMargin
    val original = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toBeExpression
    val java = original.toJavaState
    val roundTripped = java.toPythonState

    assert(java.toJavaCode.contains("class Calculator"), clue = java.toJavaCode)
    assert(java.toJavaCode.contains("double twice("), clue = java.toJavaCode)
    assert(java.toJavaCode.contains("String label("), clue = java.toJavaCode)
    assert(!java.toJavaCode.contains("//EvaEntityName("), clue = java.toJavaCode)
    intercept[IllegalArgumentException](java.toSnapXml)
    assertEquals(roundTripped, original.toPythonState, clue = java.toJavaCode)

    // What reading the written Python defines.
    val read = ReadText.pythonProgram(roundTripped.toPythonCode, KnownDependencies.libraries).fullProgram
    val definedClasses = read.subtree.collect { case definition: BeDefineClass => definition }.toList
    assertEquals(definedClasses.size, 1, clue = roundTripped.toPythonCode)

    def snakeName(name: BeEntityName) = name.getNameIn(English, NamingStyle.SnakeCase)

    val standaloneNames = read.subtree.collect {
      case function: BeDefineFunction if function.functionTypeInfo.isMethodInClass.isEmpty => snakeName(function.functionTypeInfo.displayName)
    }.toSet
    assert(!standaloneNames.contains("twice") && !standaloneNames.contains("label"))
    val clazz = definedClasses.head
    assertEquals(snakeName(clazz.name), "calculator")
    assertEquals(clazz.attributes.map(_.variableType), List(BeDataType.Numeric))
    assertEquals(clazz.methods.map(method => snakeName(method.functionTypeInfo.displayName)), List("twice", "label"))
    assertEquals(clazz.methods.map(_.outputs.get.variableType), List(BeDataType.Numeric, BeDataType.String))
    assertEquals(clazz.methods.map(_.inputs.map(_.variableType)),
      List(List(BeDataType.Numeric), List(BeDataType.String)))
    assert(clazz.methods.forall(_.functionTypeInfo.isMethodInClass.nonEmpty))
    assert(roundTripped.toPythonCode.contains("result: float = value * 2"), clue = roundTripped.toPythonCode)
    assert(roundTripped.toPythonCode.contains("return result"), clue = roundTripped.toPythonCode)
    assert(roundTripped.toPythonCode.contains("return text"), clue = roundTripped.toPythonCode)
    assertStablePython(roundTripped)
  }

  test("Java parameter, return and local types survive conversion to Python") {
    val java = ProgrammingState.fromRaw(
      """double distance(double length, boolean enabled, String label) {
        |  double result = length;
        |  return result;
        |}
        |boolean active = true;
        |String title = "path";
        |""".stripMargin, Java, KnownDependencies.libraries)
    val converted = java.toPythonState
    assert(converted.toPythonCode.contains("def distance(length: float, enabled: bool, label: str) -> float:"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("result: float = length"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("    active: bool = True\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("    title: str = \"path\""), clue = converted.toPythonCode)
    assertEquals(converted.toBeExpression.toPythonCode.trim, converted.toPythonCode.trim)
  }

  test("Python int hints convert without a warning and stay whole numbers in Java and through Snap") {
    val hinted = ProgrammingState.fromRaw("def side(length: int) -> int:\n    forward(length)\n    return length\n\nprint(side(10))\n", Python, KnownDependencies.libraries)
    Seq(Java, SnapLanguage).foreach { target =>
      val result = ProgrammingStateConverter.convertToLanguage(hinted, target)
      assert(result.toOption.nonEmpty, result.messages.toString)
      assert(!result.losesFunctionality, s"$target: ${result.messages}")
    }
    assert(hinted.toJavaState.toString.contains("static int side(int length)"), hinted.toJavaState.toString)
    val viaSnap = hinted.toSnapStructured.toPythonState.toString
    assert(viaSnap.contains("def side(length: int) -> int:"), viaSnap)
  }

  test("unannotated parameters take the type their uses agree on and round trip to Snap") {
    val converted = ProgrammingState.fromRaw("def line(length):\n    forward(length)\nline(10)", Python, KnownDependencies.libraries).toBeExpression.toPythonState
    assert(converted.toPythonCode.contains("def line(length: int):"), clue = converted.toPythonCode)
    assert(snapOf(converted.toPythonCode).isRight, clue = converted.toPythonCode)
    assertEquals(converted.toBeExpression.toPythonCode.trim, converted.toPythonCode.trim)
  }

  test("parameters without evidence have usable Any hints") {
    val converted = ProgrammingState.fromRaw("def show(value):\n    print(value)\n", Python, KnownDependencies.libraries).toBeExpression.toPythonState
    assert(converted.toPythonCode.contains("from typing import Any\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("def show(value: Any):"), clue = converted.toPythonCode)
    assertEquals(converted.toBeExpression.toPythonCode.trim, converted.toPythonCode.trim)
  }
}
