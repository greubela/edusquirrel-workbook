package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.core.datastructures.uml.{UmlClassDiagram, UmlClassOrigin}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.{KnownDependencies, ProgrammingEnvironment}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateInternalRepresentation
import munit.FunSuite
import upickle.default.*

class UmlClassDiagramSpec extends FunSuite {
  test("converted turtle programs expose their library class, a dependency, in the reusable UML model") {
    val source = ProgrammingState.fromRaw("import turtle\nturtle.forward(20)\n", Python).toJavaState
    assert(!JavaUmlDiagram(source).classes.exists(_.name == "Turtle"), "the library is not part of the program")
    val diagram = JavaUmlDiagram.external(KnownDependencies.providedIn(source.availableDependencies, ProgrammingEnvironment.all), None)
    val turtle = diagram.classes.find(_.name == "Turtle").getOrElse(fail(source.toString))
    assert(turtle.functions.exists(_.name == "forward"))
  }

  test("a verbatim library definition is a read-only library box; an edited copy is the program's own class") {
    // As in a downloaded project, which adds the library's class after the program.
    val source = ProgrammingState.fromRaw("forward(10)", Python).toJavaCode + "\n\n" + it.evadid.vm.conversion.dependencies.KnownDependencies.turtle.definition(it.evadid.core.datastructures.language.AppLanguage.Java).get
    def origins(code: String) = JavaUmlDiagram(ProgrammingStateInternalRepresentation.fromRaw(code, Java)).classes.map(value => value.name -> value.origin)
    // The verbatim library leaves the program: it is a dependency, shown from there as a read-only library box.
    assertEquals(origins(source), Seq("Main" -> UmlClassOrigin.Program))
    assertEquals(origins(source.replace("move(distance);", "move(2 * distance);")),
      Seq("Main" -> UmlClassOrigin.Program, "Turtle" -> UmlClassOrigin.Program))
    assertEquals(JavaUmlDiagram(ProgrammingStateInternalRepresentation.fromRaw(source, Java)).editable.classes.map(_.name), Seq("Main"))
  }

  test("libraries that add to a class of the same name share one box holding the union of their members") {
    val external = JavaUmlDiagram.external(Seq(KnownDependencies.squareRoot, KnownDependencies.random), None)
    assertEquals(external.classes.map(_.name), Seq("Math"))
    val labels = external.classes.head.functions.map(_.label)
    assert(labels.contains("+sqrt(a: double): double") && labels.contains("+random(): double"), labels.toString)
    assertEquals(labels.distinct, labels, "each member once")
  }

  test("libraries and unknown dependencies a program uses become read-only boxes in their Java form") {
    val program = ProgrammingStateInternalRepresentation.fromRaw(
      "class Main { static void main(String[] a) { System.out.println(1); System.out2.println(2); Object limit = Config.screen.limit; Helper.run(4, 5); } }", Java)
    val analysis = ProgramAnalysis.of(program)
    val external = JavaUmlDiagram.external(KnownDependencies.providedIn(program.availableDependencies, ProgrammingEnvironment.all), analysis.unknownDependency)
    def box(name: String) = external.classes.find(_.name == name).getOrElse(fail(external.classes.map(_.name).toString))
    assertEquals(box("PrintStream").origin, UmlClassOrigin.Library)
    // java.lang's API as its stub declares it, also what the program does not call.
    assertEquals(box("PrintStream").functions.map(_.label), Seq("+print(x: Object): void", "+println(): void", "+println(x: Object): void"))
    // java.lang's `System` is recognized; the program's `out2` is implied by its use but defined nowhere.
    assertEquals(box("System").origin, UmlClassOrigin.Library)
    assertEquals(box("System").attributes.map(member => member.label -> member.implied),
      Seq("+out: PrintStream" -> false, "+err: PrintStream" -> false, "+out2: SystemOut2" -> true))
    assert(box("System").attributes.forall(_.isStatic))
    assertEquals(box("SystemOut2").origin, UmlClassOrigin.Unknown)
    assert(Seq("SystemOut2", "Helper", "Config", "ConfigScreen").flatMap(box(_).members).forall(_.implied))
    assertEquals(box("SystemOut2").functions.map(_.label), Seq("+println(arg0)"))
    assert(!box("SystemOut2").functions.exists(_.isStatic))
    assertEquals(box("Helper").functions.map(_.label), Seq("+run(arg0, arg1)"))
    assertEquals(box("Config").attributes.map(_.label), Seq("+screen: ConfigScreen"))
    assertEquals(box("ConfigScreen").attributes.map(_.label), Seq("+limit"))
    assert(external.classes.forall(!_.origin.editable))
    val diagram = JavaUmlDiagram(program).including(external)
    assertEquals(diagram.classes.head.name, "Main")
    assertEquals(diagram.editable.classes.map(_.name), Seq("Main"))
  }

  test("a program without unknown uses shows only recognized library boxes, without java.lang's System") {
    val program = ProgrammingState.fromRaw("forward(10)", Python).toJavaState
    val analysis = ProgramAnalysis.of(program)
    val external = JavaUmlDiagram.external(KnownDependencies.providedIn(program.availableDependencies, ProgrammingEnvironment.all), analysis.unknownDependency)
    assertEquals(external.classes.map(value => value.name -> value.origin), Seq("Turtle" -> UmlClassOrigin.Library))
    assert(external.classes.flatMap(_.members).forall(!_.implied))
  }

  test("Python shows the modules it uses read-only, recognized members apart from implied ones") {
    val program = ProgrammingState.fromRaw("import turtle\nturtle.forward(10)\nprint('x')\nturtle.spin(2)\nfoo.bar(3)\n", Python)
    val analysis = ProgramAnalysis.of(program)
    val external = PythonUmlDiagram.external(KnownDependencies.providedIn(program.availableDependencies, ProgrammingEnvironment.all), analysis.unknownDependency)
    def box(name: String) = external.classes.find(_.name == name).getOrElse(fail(external.classes.map(_.name).toString))
    assertEquals(external.classes.map(value => value.name -> value.origin),
      Seq("turtle" -> UmlClassOrigin.Library, "builtins" -> UmlClassOrigin.Library, "foo" -> UmlClassOrigin.Unknown))
    val turtle = box("turtle").functions
    assert(turtle.exists(member => member.label == "+forward(distance)" && !member.implied && member.isStatic), turtle.toString)
    assert(turtle.exists(_.name == "penup"), "Python's spelling of the turtle commands")
    assertEquals(turtle.filter(_.implied).map(_.label), Seq("+spin(arg0)"))
    assertEquals(box("builtins").functions.map(_.label), Seq("+print(*values, sep=\" \", end=\"\\n\", file=None)"))
    assertEquals(box("foo").functions.map(member => member.label -> member.implied), Seq("+bar(arg0)" -> true))
    assertEquals(turtle.map(_.key).distinct.size, turtle.size)

    val diagram = PythonUmlDiagram(program.toPythonState).including(external)
    assertEquals(diagram.editable.classes.map(_.name), Seq("__main__"))
  }
}
