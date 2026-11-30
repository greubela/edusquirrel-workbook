package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite

class DependencySpec extends FunSuite {
  private def nodes(state: ProgrammingState) = state.toBeExpression.expression.subtree
  private def intrinsics(state: ProgrammingState) = nodes(state).collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet
  /** The classes and functions the program defines besides its entry function `main`. */
  private def userDefinitions(state: ProgrammingState) = nodes(state).collect {
    case definition: BeDefineClass => definition.name.universalInterpretation()
    case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty && definition.intrinsic.isEmpty &&
        definition.functionTypeInfo.funcType == BeDefineFunction.Function => definition.functionTypeInfo.displayName.universalInterpretation()
  }.toSet - it.evadid.vm.naming.BeEntityName.fromCodeString("main").universalInterpretation()

  test("default dependencies are serializable definition structures with their supplied classes") {
    import upickle.default.*
    import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
    val dependency: BeExpression = KnownDependencies.system
    assert(dependency.isInstanceOf[BeDefineStructure])
    assertEquals(KnownDependencies.system.definedClasses.map(_.name.universalInterpretation()), List("SystemFunctionality"))
    assertEquals(read[BeExpression](write(dependency)), dependency)
  }

  test("turtle programs carry the library each language needs and parse it back as the library, not a user class") {
    val python = ProgrammingState.fromRaw("forward(100)\nright(90)\nforward(50)", Python)
    val converted = python.toJavaCode
    assert(!converted.contains("class Turtle"), "the converted program names the library as a dependency only: " + converted)
    assert(python.toJavaStructured.availableDependencies.contains(KnownDependencies.turtle))
    val java = converted + "\n\n" + KnownDependencies.turtle.definition(Java).get
    assert(java.contains("public static void forward(double distance)"), java)
    assertEquals(KnownDependencies.requiredBy(python.toBeExpression.expression), Seq(KnownDependencies.turtle))
    val fromJava = ProgrammingState.fromRaw(java, Java)
    assertEquals(userDefinitions(fromJava), Set.empty[String], "the library class is not a user definition")
    assertEquals(intrinsics(fromJava), Set(BeIntrinsic.Turtle))
    val backToPython = fromJava.toPythonCode
    assert(backToPython.startsWith("import turtle\n"), backToPython)
    assert(!backToPython.contains("class Turtle"), backToPython)
    assertEquals(fromJava.toBeExpression.turtleCommandExecutionInfo.completedCommands, python.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }

  test("Java -> Snap -> Java keeps the turtle a dependency, out of the program's classes and source") {
    val java = ProgrammingState.fromRaw("public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(12);\n  }\n}\n", Java)
    val back = java.convertToLanguage(SnapLanguage).finalState.get.convertToLanguage(Java).finalState.get
    assert(!back.toString.contains("class Turtle"), back.toString)
    assert(back.availableDependencies.contains(KnownDependencies.turtle))
    assertEquals(userDefinitions(back).filter(_.toLowerCase.contains("turtle")), Set.empty[String])
  }

  test("a verbatim library class in Java text (an answer saved before, a pasted download) becomes a dependency") {
    val program = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}"
    val state = ProgrammingStateJavaStructured.fromRaw(program + "\n\n" + KnownDependencies.turtle.definition(Java).get)
    assertEquals(state.toString, program)
    assert(state.availableDependencies.contains(KnownDependencies.turtle))
    val edited = ProgrammingStateJavaStructured.fromRaw(program + "\n\n" +
      KnownDependencies.turtle.definition(Java).get.replace("move(distance);", "move(2 * distance);"))
    assert(edited.toString.contains("class Turtle"), "an edited copy is the program's own class")
    // A structured state saved with the library as one of its classes shows it as a dependency.
    val saved = ProgrammingStateJavaStructured(Map(BeEntityName.fromCodeString("Main") -> program,
      BeEntityName.fromCodeString("Turtle") -> KnownDependencies.turtle.definition(Java).get), JavaStateMetaInformation(Set.empty, mainIsModule = true))
    assertEquals(saved.toJavaStructured.toString, program)
    assert(saved.toJavaStructured.availableDependencies.contains(KnownDependencies.turtle))
  }

  test("turtle methods whose name is reserved in Java use a turtle alias that reads back") {
    val python = ProgrammingState.fromRaw("goto(10, 20)\nforward(5)", Python)
    val java = python.toJavaCode
    assert(java.contains("Turtle.setPosition(10, 20);"), java)
    assert(!java.contains("goto"), java)
    assert(ProgrammingState.fromRaw(java, Java).toPythonCode.contains("turtle.goto(10, 20)"))
  }

  test("the Java parser treats the generated Turtle class as its library, keeping program offsets") {
    val python = ProgrammingState.fromRaw("for _ in range(4):\n    forward(25)\n    right(90)\n", Python)
    val java = python.toJavaCode + "\n\n" + KnownDependencies.turtle.definition(Java).get
    val execution = ProgrammingState.fromRaw(java, Java).toBeExpression.programExecution
    assert(execution.completed, execution.status)
    assertEquals(execution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle).map(command => command.name.universalInterpretation() -> command.args),
      List.fill(4)(List("forward" -> List(25.0), "right" -> List(90.0))).flatten)
    val broken = ProgrammingState.fromRaw(java.replace("Turtle.forward(25);", "Turtle.forwrd(25);"), Java).toBeExpression
    val unknown = broken.unknownDependency.getOrElse(fail("a misspelled library call is an unknown dependency"))
    assert(unknown.toString.contains("forwrd"), unknown)
  }

  test("a changed library class is the user's own class and keeps the existing name conflict check") {
    val java = (ProgrammingState.fromRaw("forward(100)", Python).toJavaCode + "\n\n" + KnownDependencies.turtle.definition(Java).get)
      .replace("move(distance);", "move(2 * distance);")
    // The changed copy is the program's own class, not the library: its record keeps it an unsupported placeholder.
    val placeholders = ProgrammingState.fromRaw(java, Java).toBeExpression.expression.subtree.collect {
      case placeholder: it.evadid.vm.code.errors.BeExpressionUnsupported => placeholder.toString
    }
    assert(placeholders.exists(_.contains("class Turtle")), placeholders)
    assert(ProgrammingState.fromRaw(java, Java).toBeExpression.convertToLanguage(Python).hasLostFunctionality)
    // A class Turtle of the program hides the turtle library: its calls of library commands are rejected.
    val conflicting = intercept[Exception](ProgrammingState.fromRaw("class Turtle {\n    int x = 1;\n}\n\nclass Main {\n" +
      "    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n", Java).toBeExpression)
    assert(conflicting.getMessage.contains("has no method 'forward'"), conflicting.getMessage)
  }

  test("a program that depends on the turtle module cannot define its own class Turtle") {
    val java = "class Turtle {\n    int x = 1;\n}\n\nclass Main {\n    public static void main(String[] args) {\n        int y = 2;\n    }\n}\n"
    val withTurtle = ProgrammingState.fromRaw(java, Java, Set(KnownDependencies.turtle))
    val rejected = intercept[it.evadid.vm.code.errors.ProgrammingConversionException](withTurtle.toBeExpression)
    assert(rejected.getMessage.contains("conflicts with the library"), rejected.getMessage)
    // Without the module, Turtle is an ordinary class of the program.
    val own = ProgrammingState.fromRaw(java, Java)
    assert(!own.availableDependencies.contains(KnownDependencies.turtle), own.availableDependencies)
    assert(userDefinitions(own).contains("turtle"), userDefinitions(own))
  }

  test("text behind a URL needs a helper in Python and Java and the url reporter in Snap") {
    val python = ProgrammingState.fromRaw("page = fetch_text(\"https://example.org\")\nprint(page)", Python)
    assertEquals(intrinsics(python), Set(BeIntrinsic.FetchText, BeIntrinsic.Print))
    val printedPython = python.toBeExpression.toPythonCode
    assert(printedPython.contains("def fetch_text(url: str) -> str:"), printedPython)
    assert(printedPython.contains("urllib.request.urlopen(url)"), printedPython)
    assertEquals(userDefinitions(ProgrammingState.fromRaw(printedPython, Python)), Set.empty[String], "the helper is library code")
    val java = python.toJavaCode
    assert(!java.contains("class Web") && java.contains("Web.fetchText(\"https://example.org\")"), java)
    assert(python.toJavaStructured.availableDependencies.exists(dependency => dependency.definition(Java).exists(_.contains("class Web {"))),
      "the helper class is the program's dependency")
    assert(java.contains("System.out.println(page);"), java)
    // The converted state keeps its Main as module code; the same text read raw has a class Main.
    assertEquals(python.toJavaStructured.toPythonCode, printedPython)
    assert(ProgrammingState.fromRaw(java, Java).toPythonCode.contains("class Main:"))
    val snap = python.toSnapXml
    assert(snap.contains("""<block s="reportURL">"""), snap)
    assert(snap.contains("""<block s="bubble">"""), snap)
    assertEquals(ProgrammingState.fromRaw(snap, SnapLanguage).toPythonCode.linesIterator.count(_.contains("fetch_text(")), 2)
  }

  test("standard output and the error stream convert to Python and to Snap's say and think bubbles") {
    val java = ProgrammingState.fromRaw(
      "public class Zeichnung {\n  public static void main(String[] args) {\n    System.out.println(\"hi!\");\n    System.err.println(\"oh!\");\n  }\n}", Java)
    assertEquals(intrinsics(java), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val python = java.toPythonCode
    assert(python.contains("print(\"hi!\")") && python.contains("print(\"oh!\", file=sys.stderr)"), python)
    assertEquals(intrinsics(ProgrammingState.fromRaw(python, Python)), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val snap = java.toSnapXml
    assert(snap.contains("""<block s="bubble"><l>hi!</l></block>"""), snap)
    assert(snap.contains("""<block s="doThink"><l>oh!</l></block>"""), snap)
    val back = ProgrammingState.fromRaw(snap, SnapLanguage)
    assertEquals(intrinsics(back), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val printed = back.toJavaCode
    assert(printed.contains("System.out.println(\"hi!\");") && printed.contains("System.err.println(\"oh!\");"), printed)
  }

  test("an edited helper is an ordinary user function") {
    val edited = ProgrammingState.fromRaw("def fetch_text(url: str) -> str:\n    return url\nprint(fetch_text(\"x\"))", Python)
    assertEquals(userDefinitions(edited), Set("fetch_text"))
    assertEquals(intrinsics(edited), Set(BeIntrinsic.Print))
  }
}
