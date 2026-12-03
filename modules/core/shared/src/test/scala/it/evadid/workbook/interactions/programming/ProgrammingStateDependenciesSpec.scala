package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment, ProgrammingLibrary}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Dependencies are part of every programming state: detected from text, kept by edits and conversions. */
class ProgrammingStateDependenciesSpec extends FunSuite {
  import KnownDependencies.{system, turtle, fetchText}

  test("raw text records the libraries it calls, also when it does not compile") {
    val java = ProgrammingState.fromRaw("class Main { static void main(String[] a) { System.out.println(1); Turtle.forward(", Java)
    assertEquals(java.availableDependencies, Set(system, turtle))
    val python = ProgrammingState.fromRaw("print('x')\ndef broken(:\n    forward(10)\n", Python)
    assertEquals(python.availableDependencies, Set(system, turtle))
    assertEquals(ProgrammingState.fromRaw("x = fetch_text('https://example.invalid')", Python).availableDependencies, Set(fetchText))
    assertEquals(ProgrammingState.fromRaw("import turtle\n", Python).availableDependencies, Set(turtle))
  }

  test("a library class a downloaded project contains is its dependency, also when the program does not call it") {
    Seq(turtle, fetchText, KnownDependencies.modulo).foreach { dependency =>
      val source = "class Main { }\n\n" + dependency.definition(Java).get
      val state = ProgrammingStateInternalRepresentation.fromRaw(source, Java)
      assert(state.availableDependencies.contains(dependency), s"${dependency.structureName}: ${state.availableDependencies}")
    }
  }

  test("allowed dependencies are added to the detected ones") {
    assertEquals(ProgrammingState.fromRaw("x = 1", Python, Set(turtle)).availableDependencies, Set(turtle))
    assertEquals(ProgrammingState.fromRaw("", SnapLanguage, Set(system)).availableDependencies, Set(system))
  }

  test("an edit that stops compiling keeps the dependencies the program had") {
    val state = ProgrammingStateInternalRepresentation.fromRaw("class Main { static void main(String[] a) { System.out.println(1); } }", Java)
    val broken = state.withClasses(state.definedClasses.view.mapValues(_ => "class Main { static void main(String[] a) {").toMap)
    assertEquals(broken.availableDependencies, Set(system))
    assertEquals(KnownDependencies.providedIn(broken.availableDependencies, ProgrammingEnvironment.all), Seq(system))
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
    val state = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python)
    assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state)).availableDependencies, Set(turtle, system))
    val snap = state.toSnapScalaModel
    assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(snap)).availableDependencies, snap.availableDependencies)
  }

  test("views show only the dependencies the exercise provides") {
    val state = ProgrammingState.fromRaw("forward(1)\nprint(2)", Python)
    assertEquals(KnownDependencies.providedIn(state.availableDependencies, ProgrammingEnvironment.of(ProgrammingLibrary.System)), Seq(system))
  }
}
