package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.SyntaxShape
import it.evadid.vm.conversion.layer.Program
import munit.FunSuite

class PythonSourcePatternsSpec extends FunSuite {
  private def program(source: String) = Program(globalCode = Vector(PythonProgramParser.parseModule(PythonFrontend.module, source)))

  /** The module's statements after `pattern`, without positions. */
  private def applied(pattern: PythonTreePattern, source: String): String =
    pattern.applyTo(program(source).map(NormalizePython.module))._1.globalCode.head.statements.map(SyntaxShape.of).mkString("; ")

  /** The module's statements after normalizing, without positions. */
  private def normalized(source: String): String =
    NormalizePython.module(program(source).globalCode.head).statements.map(SyntaxShape.of).mkString("; ")

  test("the module-level main guard becomes module code; one with else stays") {
    assertEquals(applied(RemoveMainGuard, "if __name__ == \"__main__\":\n    main()\n"),
      "PythonExpressionStatement(PythonCall(PythonName(main) []))")
    assert(applied(RemoveMainGuard, "if __name__ == '__main__':\n    main()\nelse:\n    pass\n").startsWith("PythonIf"))
  }

  test("normalizing expands augmented assignments, also on subscripts") {
    assertEquals(normalized("xs[0] += 1\n"),
      "PythonAssignment(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) None " +
        "Some(PythonBinary(PythonSubscript(PythonName(xs) [PythonLiteral(Integer 0)]) Plus PythonLiteral(Integer 1))))")
  }

  test("normalizing makes chained comparisons conjunctions") {
    assertEquals(normalized("b = 0 < x < 9\n"),
      "PythonAssignment(PythonName(b) None Some(PythonBinary(PythonBinary(PythonLiteral(Integer 0) Less PythonName(x)) And " +
        "PythonBinary(PythonName(x) Less PythonLiteral(Integer 9)))))")
  }

  test("printing to the error stream becomes print_to_err") {
    assertEquals(applied(PrintToErrorStream, "print(\"x\", file=sys.stderr)\n"),
      "PythonExpressionStatement(PythonCall(PythonName(print_to_err) [PythonLiteral(Text \"x\")]))")
  }

  test("a method without self becomes a static method; __init__, methods with self and declared static or class methods stay") {
    val source = "class Box:\n    def make():\n        pass\n    def size(x):\n        pass\n    def __init__(self):\n        pass\n" +
      "    def grow(self):\n        pass\n    @staticmethod\n    def other():\n        pass\n    @classmethod\n    def build(cls):\n        pass\n"
    val shapes = MethodWithoutSelfIsStatic.applyTo(program(source).map(NormalizePython.module))._1.globalCode.head.statements.head match {
      case owner: PythonClassDef[?] => owner.members.collect { case method: PythonFunctionDef[?] => method.name -> method.decorators }
      case other => fail(s"a class, not $other")
    }
    assertEquals(shapes, Vector("make" -> Vector("staticmethod"), "size" -> Vector("staticmethod"), "__init__" -> Vector.empty,
      "grow" -> Vector.empty, "other" -> Vector("staticmethod"), "build" -> Vector("classmethod")))
  }
}
