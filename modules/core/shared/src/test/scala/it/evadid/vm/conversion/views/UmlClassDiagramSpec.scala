package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, Scala}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.uml.{LibraryMembers, UmlClassDiagram, UmlClassOrigin}
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleIdPathBased, SourceKind, TextBasedProgramModule}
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

  test("a Scala class's attributes among its parameters are attributes; its constructor takes their names and types") {
    val diagram = ModuleCodeUmlDiagram(ProgrammingStateTextBased.fromRaw("class Dog(private var age: Int = 1, name: String)\n", Scala))
    assertEquals(box(diagram, "Dog").attributes.map(_.label), Seq("-age: Int"))
    assertEquals(box(diagram, "Dog").functions.map(_.label), Seq("+Dog(age: Int = 1, name: String)"))
  }

  test("library boxes come from the state's dependencies, also while the program does not read") {
    val broken = ProgrammingStateTextBased.fromRaw("class Main { static void main(String[] a) {", Java, Set(turtle))
    assertEquals(ExternalUmlClasses.libraries(Java, broken.availableDependencies).classes.map(value => value.name -> value.origin),
      Seq("Turtle" -> UmlClassOrigin.Library(Set(turtle))))
  }

  test("a library class, also an edited copy, is a read-only library box, not a class of the program") {
    // As in a downloaded project, which adds the library's class after the program.
    val source = ProgrammingState.fromRaw("forward(10)", Python, Set(turtle)).toJavaCode + "\n\n" + turtle.definition(Java).get

    val module = ProgrammingStateTextBased.fromRaw(source, Java).modules.head.id

    def origins(code: String) = JavaUmlDiagram(ProgrammingStateTextBased.fromRaw(code, Java)).classes.map(value => value.name -> value.origin)
    // The verbatim library leaves the program: it is a dependency, shown from there as a read-only library box.
    assertEquals(origins(source), Seq("Main" -> UmlClassOrigin.Program(Some(module))))
    assertEquals(origins(source.replace("move(distance);", "move(2 * distance);")), Seq("Main" -> UmlClassOrigin.Program(Some(module))))
    assertEquals(JavaUmlDiagram(ProgrammingStateTextBased.fromRaw(source, Java)).editable.classes.map(_.name), Seq("Main"))
  }

  test("libraries that add to a class of the same name share one box holding the union of their members") {
    val external = ExternalUmlClasses.libraries(Java, Set(KnownDependencies.squareRoot, KnownDependencies.random))
    assertEquals(external.classes.map(_.name), Seq("Math"))
    assertEquals(external.classes.head.origin, UmlClassOrigin.Library(Set(KnownDependencies.squareRoot, KnownDependencies.random)))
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
    assert(libraries.classes.forall(_.origin == UmlClassOrigin.Library(Set(system))))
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
      Seq("Turtle" -> UmlClassOrigin.Library(Set(turtle))))
  }

  test("Python shows the modules it depends on read-only, and what it implies in unknown boxes apart from them") {
    val program = ProgrammingState.fromRaw("import turtle\nturtle.forward(10)\nprint('x')\nturtle.spin(2)\nfoo.bar(3)\n", Python, Set(turtle, system))
    val libraries = ExternalUmlClasses.libraries(Python, program.availableDependencies)
    val unknown = ExternalUmlClasses.unknown(ProgramAnalysis.of(program).unknownDependency.get)
    assertEquals(libraries.classes.map(value => value.name -> value.origin),
      Seq("turtle" -> UmlClassOrigin.Library(Set(turtle)), "builtins" -> UmlClassOrigin.Library(Set(system))))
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

  /** The box's members listed for a program of `modules` and its number of unused ones, by box name, compact. */
  private def listed(program: ProgrammingStateTextBased): Map[String, (Seq[String], Int)] = {
    val used = ProgramAnalysis.of(program).usedPaths
    ExternalUmlClasses.libraries(program.associatedLanguage, KnownDependencies.all.toSet).ofProgram(program.availableDependencies, used).classes.map { box =>
      val members = LibraryMembers.of(box.members, used, showUnused = false)
      box.name -> (members.listed.map(_.name) -> members.unused)
    }.toMap
  }

  private def listed(code: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): Map[String, (Seq[String], Int)] =
    listed(ProgrammingStateTextBased.fromRaw(code, language, dependencies))

  test("library boxes list what a Java program uses, as its normalized text names it; helper classes show once used") {
    val java = listed("""class Main {
      |  static void main(String[] args) {
      |    Turtle.forward(10); Turtle.left(90); Robot.linksDrehen();
      |    System.out.println(WorkbookHelper.split("a,b", ","));
      |    double x = Math.pow(2, 3) + Math.PI + Math.floorMod(-3, 2) + Math.floor(2.5);
      |  }
      |}""".stripMargin, Java, Set(turtle, system, KnownDependencies.robot, KnownDependencies.fetchText))
    assertEquals(java("Turtle")._1, Seq("forward", "turnLeft"))
    assertEquals(java("Robot")._1, Seq("turnLeft"), "the other spelling is normalized to this one")
    assertEquals(java("WorkbookHelper")._1, Seq("split"))
    assertEquals(java("Math")._1, Seq("PI", "pow", "floor", "floorMod"), "not `floorDiv`")
    assertEquals(java("System"), Seq("out", "err") -> 1, "a single unused member is no reason for a row")
    assertEquals(java("PrintStream")._1, Seq("print", "println", "println"), "not hidden: only `print` is unused")
    assertEquals(java("Web"), Seq("fetchText") -> 1)

    assertEquals(listed("class Main { static void main(String[] args) { int a = 7 % 3; } }", Java, Set(turtle)).map((name, members) => name -> members._1),
      Map("Turtle" -> Nil), "an unused library of the exercise stays, empty; no helper shows")
  }

  test("library boxes list what a Python program uses: a name alone is a library's when it is imported") {
    val python = listed("import turtle\nturtle.fd(10)\nprint(2 ** 3, end='')\n", Python, Set(turtle))
    assertEquals(python.keySet, Set("turtle", "builtins"), "`**` is Python's own operator, not `math.pow`")
    assertEquals(python("turtle")._1, Seq("forward"))
    assertEquals(python("builtins"), Seq("print") -> 0)
    val imported = listed("from math import sqrt, pi\nimport random\nx = sqrt(pi) + random.random()\n", Python)
    assertEquals(imported("math")._1, Seq("pi", "sqrt"))
    assertEquals(imported("random")._1, Seq("random"))
    assertEquals(listed("from turtle import *\nfd(10)\n", Python, Set(turtle))("turtle")._1, Seq("forward"))
    assertEquals(listed("def forward(x):\n    return x\nforward(3)\n", Python, Set(turtle))("turtle")._1, Nil, "the program's own function")
    assertEquals(listed("x = fetch_text('https://example.org')\n", Python, Set(KnownDependencies.fetchText))("fetch_text"), Seq("fetch_text") -> 0)
  }

  test("library boxes list what any module of a program uses") {
    def program(kind: SourceKind, modules: (String, String)*) = ProgrammingStateTextBased(modules.toVector.map((path, text) =>
      TextBasedProgramModule(ModuleIdPathBased(path), ModuleFormat(kind, ModuleEncoding.Source), text)), Set(turtle))

    val java = listed(program(SourceKind.JavaCompilationUnit,
      "Main.java" -> "class Main { public static void main(String[] args) { Helfer.zeichne(3); System.out.println(1); } }",
      "Helfer.java" -> "class Helfer { static void zeichne(int n) { Turtle.forward(n); } }"))
    assertEquals(java("Turtle")._1, Seq("forward"))
    assertEquals(java.keySet, Set("Turtle", "System", "PrintStream"))

    val python = listed(program(SourceKind.PythonModule,
      "main.py" -> "from helfer import zeichne\nimport turtle\nzeichne(3)\nturtle.left(3)\n",
      "helfer.py" -> "from turtle import *\nfrom math import sqrt\ndef zeichne(n):\n    fd(sqrt(n))\n"))
    assertEquals(python("turtle")._1, Seq("forward", "left"))
    assertEquals(python("math")._1, Seq("sqrt"))
  }
}
