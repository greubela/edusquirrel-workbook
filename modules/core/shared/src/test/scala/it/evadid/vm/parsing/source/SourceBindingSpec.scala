package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.ReadText
import it.evadid.vm.conversion.javacode.{JavaFrontend, JavaMethodDef}
import it.evadid.vm.conversion.pythoncode.{PythonFrontend, PythonFunctionDef}
import munit.FunSuite

/** Which definition of the shared tree each function as written became ([[it.evadid.vm.conversion.ReadProgram.sourceFunctions]]). */
class SourceBindingSpec extends FunSuite {
  private def javaMethods(text: String) = JavaFrontend.parse(JavaFrontend.single(text)).orThrow.program.classDefinitions.head.subtree
    .collect { case method: JavaMethodDef[?] => method }.toVector
  private def pythonFunctions(text: String) = PythonFrontend.parse(PythonFrontend.single(text)).orThrow.program.globalCode.head.subtree
    .collect { case function: PythonFunctionDef[?] => function }.toVector

  test("same-arity Java overloads retain their syntax but have no shared binding") {
    val text = "class Box { int f(int n) { return n; } String f(String text) { return text; } }"
    val methods = javaMethods(text)
    assertEquals(methods.map(_.parameters.head.name), Vector("n", "text"))
    val functions = ReadText.java(text).orThrow.sourceFunctions
    assert(methods.forall(method => !functions.contains(method.span)), "overloads have no shared dispatch")
  }

  test("nested Python functions retain source identities without claiming a shared binding") {
    val text = "def f(outer):\n    def f(inner):\n        return inner + 1\n    return f(outer)\n"
    val functions = pythonFunctions(text)
    val bound = ReadText.python(text).orThrow.sourceFunctions
    assertEquals(functions.map(_.parameters.head.name), Vector("outer", "inner"))
    assertEquals(functions.map(function => bound.get(function.span).map(_.inputs.head.name.spelling())), Vector(Some("outer"), None))
  }

  test("the entry function main is associated with its definition in the final tree, an empty one with none") {
    def definitions(text: String) = {
      val bound = ReadText.python(text).orThrow.sourceFunctions
      pythonFunctions(text).map(function => bound.get(function.span))
    }
    assertEquals(definitions("def main():\n    forward(10)\nmain()\n").map(_.map(_.functionTypeInfo.displayName.universalInterpretation())),
      Vector(Some(it.evadid.vm.naming.BeEntityName.fromCodeString("main").universalInterpretation())))
    assertEquals(definitions("def main():\n    pass\nmain()\n"), Vector(None), "an empty main starts nothing and is dropped")
  }
}
