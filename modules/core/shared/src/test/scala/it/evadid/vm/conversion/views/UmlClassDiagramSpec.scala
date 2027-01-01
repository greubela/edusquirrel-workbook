package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, Python}
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.uml.{UmlClassDiagram, UmlClassOrigin}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingStateTextBased
import munit.FunSuite

class UmlClassDiagramSpec extends FunSuite {

  import KnownDependencies.{system, turtle}

  private def box(diagram: UmlClassDiagram, name: String) =
    diagram.classes.find(_.name == name).getOrElse(fail(diagram.classes.map(_.name).toString))

  test("converted turtle programs expose their library class, a dependency, in the reusable UML model") {
    val source = ProgrammingState.fromRaw("import turtle\nturtle.forward(20)\n", Python, Set(turtle)).toJavaState
    assert(!JavaUmlDiagram(source).classes.exists(_.name == "Turtle"), "the library is not part of the program")
    val diagram = ExternalUmlClasses.libraries(Java, source.availableDependencies)
    assert(box(diagram, "Turtle").functions.exists(_.name == "forward"))
  }

  test("library boxes come from the state's dependencies, also while the program does not read") {
    val broken = ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] a) {", Java, Set(turtle))
    assertEquals(ExternalUmlClasses.libraries(Java, broken.availableDependencies).classes.map(value => value.name -> value.origin),
      Seq("Turtle" -> UmlClassOrigin.Library))
  }

  test("a library class, also an edited copy, is a read-only library box, not a class of the program") {
    // As in a downloaded project, which adds the library's class after the program.
    val source = ProgrammingState.fromRaw("forward(10)", Python, Set(turtle)).toJavaCode + "\n\n" + turtle.definition(Java).get

    def origins(code: String) = JavaUmlDiagram(ProgrammingStateTextBased.fromRaw(code, Java)).classes.map(value => value.name -> value.origin)
    // The verbatim library leaves the program: it is a dependency, shown from there as a read-only library box.
    assertEquals(origins(source), Seq("Main" -> UmlClassOrigin.Program))
    assertEquals(origins(source.replace("move(distance);", "move(2 * distance);")), Seq("Main" -> UmlClassOrigin.Program))
    assertEquals(JavaUmlDiagram(ProgrammingStateTextBased.fromRaw(source, Java)).editable.classes.map(_.name), Seq("Main"))
  }

  test("libraries that add to a class of the same name share one box holding the union of their members") {
    val external = ExternalUmlClasses.libraries(Java, Set(KnownDependencies.squareRoot, KnownDependencies.random))
    assertEquals(external.classes.map(_.name), Seq("Math"))
    val labels = external.classes.head.functions.map(_.label)
    assert(labels.contains("+sqrt(a: double): double") && labels.contains("+random(): double"), labels.toString)
    assertEquals(labels.distinct, labels, "each member once")
  }

  test("libraries and unknown dependencies a program uses become separate read-only diagrams in their Java form") {
    val program = ProgrammingStateTextBased.fromRaw(
      "class Main { static void main(String[] a) { System.out.println(1); System.out2.println(2); Object limit = Config.screen.limit; Helper.run(4, 5); } }",
      Java, Set(system))
    val libraries = ExternalUmlClasses.libraries(Java, program.availableDependencies)
    val unknown = ExternalUmlClasses.unknown(ProgramAnalysis.of(program).unknownDependency.get)
    assert(libraries.classes.forall(_.origin == UmlClassOrigin.Library))
    // java.lang's API as its stub declares it, also what the program does not call.
    assertEquals(box(libraries, "PrintStream").functions.map(_.label), Seq("+print(x: Object)", "+println()", "+println(x: Object)"))
    assertEquals(box(libraries, "System").attributes.map(member => member.label -> member.implied),
      Seq("+out: PrintStream" -> false, "+err: PrintStream" -> false))
    // The program's `out2` is implied by its use but defined nowhere: an unknown `System` box next to the library's.
    assertEquals(box(unknown, "System").attributes.map(_.label), Seq("+out2: SystemOut2"))
    assert(box(unknown, "System").attributes.forall(_.isStatic))
    assert(unknown.classes.forall(_.origin == UmlClassOrigin.Unknown))
    assert(unknown.classes.flatMap(_.members).forall(_.implied))
    assertEquals(box(unknown, "SystemOut2").functions.map(_.label), Seq("+println(arg0)"))
    assert(!box(unknown, "SystemOut2").functions.exists(_.isStatic))
    assertEquals(box(unknown, "Helper").functions.map(_.label), Seq("+run(arg0, arg1)"))
    assertEquals(box(unknown, "Config").attributes.map(_.label), Seq("+screen: ConfigScreen"))
    assertEquals(box(unknown, "ConfigScreen").attributes.map(_.label), Seq("+limit"))
    val diagram = JavaUmlDiagram(program).including(libraries)
    assertEquals(diagram.classes.head.name, "Main")
    assertEquals(diagram.editable.classes.map(_.name), Seq("Main"))
  }

  test("a program without unknown uses has no unknown dependency") {
    val program = ProgrammingState.fromRaw("forward(10)", Python, Set(turtle)).toJavaState
    assertEquals(ProgramAnalysis.of(program).unknownDependency, None)
    assertEquals(ExternalUmlClasses.libraries(Java, program.availableDependencies).classes.map(value => value.name -> value.origin),
      Seq("Turtle" -> UmlClassOrigin.Library))
  }

  test("Python shows the modules it depends on read-only, and what it implies in unknown boxes apart from them") {
    val program = ProgrammingState.fromRaw("import turtle\nturtle.forward(10)\nprint('x')\nturtle.spin(2)\nfoo.bar(3)\n", Python, Set(turtle, system))
    val libraries = ExternalUmlClasses.libraries(Python, program.availableDependencies)
    val unknown = ExternalUmlClasses.unknown(ProgramAnalysis.of(program).unknownDependency.get)
    assertEquals(libraries.classes.map(value => value.name -> value.origin),
      Seq("turtle" -> UmlClassOrigin.Library, "builtins" -> UmlClassOrigin.Library))
    val turtleModule = box(libraries, "turtle").functions
    assert(turtleModule.exists(member => member.label == "+forward(distance)" && !member.implied && member.isStatic), turtleModule.toString)
    assert(turtleModule.exists(_.name == "penup"), "Python's spelling of the turtle commands")
    assertEquals(turtleModule.map(_.key).distinct.size, turtleModule.size)
    assertEquals(box(libraries, "builtins").functions.map(_.label), Seq("+print(*values, sep=\" \", end=\"\\n\", file=None)"))
    assertEquals(unknown.classes.map(value => value.name -> value.origin),
      Seq("turtle" -> UmlClassOrigin.Unknown, "foo" -> UmlClassOrigin.Unknown))
    assertEquals(box(unknown, "turtle").functions.map(member => member.label -> member.implied), Seq("+spin(arg0)" -> true))
    assertEquals(box(unknown, "foo").functions.map(member => member.label -> member.implied), Seq("+bar(arg0)" -> true))

    val diagram = ModuleCodeUmlDiagram(program.toPythonState).including(libraries)
    assertEquals(diagram.editable.classes.map(_.name), Seq("__main__"))
  }

  test("library boxes show only what the program uses, in whatever spelling, and stay while nothing is used") {
    def used(language: ProgrammingLanguage, code: String, dependencies: BeDependency*) =
      ProgrammingStateConverter.usedLibraryUmlDiagram(ProgrammingStateTextBased.fromRaw(code, language, dependencies.toSet))
        .classes.map(value => value.name -> value.members.map(_.name).distinct)

    val java =
      """class Main {
        |    static void forward(int steps) { }
        |    public static void main(String[] args) {
        |        for (String part : WorkbookHelper.characters(WorkbookHelper.readLine("?"))) {
        |            System.out.println(WorkbookHelper.split(part, ",").get(0));
        |        }
        |        Turtle.fd(WorkbookHelper.randomBetween(1, 6));
        |        forward(3);
        |    }
        |}""".stripMargin
    assertEquals(used(Java, java, turtle, KnownDependencies.workbookHelper, system, KnownDependencies.fetchText).toMap, Map(
      "Turtle" -> Seq("forward"), "WorkbookHelper" -> Seq("readLine", "randomBetween", "split", "characters"),
      "System" -> Seq("out"), "PrintStream" -> Seq("println"), "Web" -> Nil))
    assertEquals(used(Python, "from turtle import *\nfd(10)\nprint(xcor())\n", turtle, system), Seq("turtle" -> Seq("forward", "xcor"), "builtins" -> Seq("print")))
    assertEquals(used(Python, "import turtle\nturtle.pu()\nRobot.schritt()\n", turtle, KnownDependencies.robot).toMap.get("turtle"), Some(Seq("penup")))
  }
}
