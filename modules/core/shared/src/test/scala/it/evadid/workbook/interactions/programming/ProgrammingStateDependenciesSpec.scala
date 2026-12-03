package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Dependencies are part of every programming state: given with its text, kept by edits and conversions. Reading
  * reports the libraries a program calls; it never adds them.
  */
class ProgrammingStateDependenciesSpec extends FunSuite {
  import KnownDependencies.{system, turtle, fetchText}

  private def raw(text: String, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage) =
    ProgrammingStateInternalRepresentation.fromRaw(text, language).raw

  test("raw text without a context has no dependencies; reading reports the libraries it calls") {
    val python = "print('x')\nforward(10)\nprint(fetch_text('https://example.invalid'))\n"
    assertEquals(ProgrammingState.fromRaw(python, Python).availableDependencies, Set.empty)
    assertEquals(ProgrammingStateConverter.calledLibraries(raw(python, Python)), Set(system, turtle, fetchText))
    val java = "class Main { static void main(String[] a) { System.out.println(1); Turtle.forward(10); } }"
    assertEquals(ProgrammingStateConverter.calledLibraries(raw(java, Java)), Set(system, turtle))
    assertEquals(ProgrammingStateConverter.calledLibraries(raw("x = max(1, 2)\n", Python)), Set.empty)
  }

  test("a library class a downloaded project contains is its dependency, also when the program does not call it") {
    Seq(turtle, fetchText, KnownDependencies.modulo).foreach { dependency =>
      val source = "class Main { }\n\n" + dependency.definition(Java).get
      val state = ProgrammingStateInternalRepresentation.fromRaw(source, Java)
      assert(state.availableDependencies.contains(dependency), s"${dependency.structureName}: ${state.availableDependencies}")
    }
  }

  test("text is read with the dependencies it is given") {
    assertEquals(ProgrammingState.fromRaw("x = 1", Python, Set(turtle)).availableDependencies, Set(turtle))
    assertEquals(ProgrammingState.fromRaw("", SnapLanguage, Set(system)).availableDependencies, Set(system))
  }

  test("an edit that stops compiling keeps the dependencies the program had") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Main { static void main(String[] a) { System.out.println(1); } }", Java, Set(system))
    val broken = state.withClasses(state.definedClasses.view.mapValues(_ => "class Main { static void main(String[] a) {").toMap)
    assertEquals(broken.availableDependencies, Set(system))
  }

  test("all three converter kinds carry the dependencies") {
    val python = ProgrammingState.fromRaw("x = 1", Python, Set(system))
    val expression = python.toBeExpression
    assert(expression.availableDependencies.contains(system))
    Seq(python.toJavaState, python.toSnapScalaModel, expression.toPythonState).foreach { state =>
      assert(state.availableDependencies.contains(system), state.getClass.getSimpleName)
    }
  }

  test("dependencies persist with the state, by name") {
    val state = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python, Set(turtle, system))
    assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state)).availableDependencies, Set(turtle, system))
    val snap = state.toSnapScalaModel
    assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(snap)).availableDependencies, snap.availableDependencies)
  }
}
