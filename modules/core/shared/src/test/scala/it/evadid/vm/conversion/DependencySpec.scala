package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.modules.BeModules
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.*
import munit.FunSuite

class DependencySpec extends FunSuite {
  private def nodes(state: ProgrammingState) = state.toBeExpression.expression.subtree

  private def intrinsics(state: ProgrammingState) = nodes(state).collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet

  /** The classes and functions the program defines besides its entry function `main`. */
  private def userDefinitions(state: ProgrammingState) = nodes(state).collect {
    case definition: BeDefineClass => definition.name.universalInterpretation()
    case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty && definition.intrinsic.isEmpty &&
      definition.functionTypeInfo.funcType == BeDefineFunction.Function => definition.universalName
  }.toSet - BeEntityName.fromCodeString("main").universalInterpretation()

  test("default dependencies are serializable definition structures with their supplied classes") {
    import upickle.default.*
    import it.evadid.vm.code.abstractions.{BeDefineStructure, BeExpression}
    val dependency: BeExpression = KnownDependencies.system
    assert(dependency.isInstanceOf[BeDefineStructure])
    assertEquals(KnownDependencies.system.definedClasses.map(_.name.universalInterpretation()), List("SystemFunctionality"))
    assertEquals(read[BeExpression](write(dependency)), dependency)
  }

  test("turtle programs carry the library each language needs and parse it back as the library, not a user class") {
    val python = ProgrammingState.fromRaw("forward(100)\nright(90)\nforward(50)", Python, KnownDependencies.libraries)
    val converted = python.toJavaCode
    assert(!converted.contains("class Turtle"), "the converted program names the library as a dependency only: " + converted)
    assert(python.toJavaState.availableDependencies.contains(KnownDependencies.turtle))
    val java = converted + "\n\n" + KnownDependencies.turtle.definition(Java).get
    assert(java.contains("public static void forward(double distance)"), java)
    assertEquals(KnownDependencies.requiredBy(python.toBeExpression.expression), Seq(KnownDependencies.turtle))
    val fromJava = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries)
    assertEquals(userDefinitions(fromJava), Set.empty[String], "the library class is not a user definition")
    assertEquals(intrinsics(fromJava), Set(BeIntrinsic.Turtle))
    val backToPython = fromJava.toPythonCode
    assert(backToPython.startsWith("import turtle\n"), backToPython)
    assert(!backToPython.contains("class Turtle"), backToPython)
    assertEquals(fromJava.toBeExpression.turtleCommandExecutionInfo.completedCommands, python.toBeExpression.turtleCommandExecutionInfo.completedCommands)
  }

  test("Java -> Snap -> Java keeps the turtle a dependency, out of the program's classes and source") {
    val java = ProgrammingState.fromRaw("public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(12);\n  }\n}\n", Java, KnownDependencies.libraries)
    val back = ProgrammingStateConverter.convertToLanguage(ProgrammingStateConverter.convertToLanguage(java, SnapLanguage).toOption.get, Java).toOption.get
    assert(!back.toString.contains("class Turtle"), back.toString)
    assert(back.availableDependencies.contains(KnownDependencies.turtle))
    assertEquals(userDefinitions(back).filter(_.toLowerCase.contains("turtle")), Set.empty[String])
  }

  test("a library class in Java text (an answer saved before, a pasted download) becomes a dependency, also an older or edited copy") {
    val program = "class Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}"
    val state = ProgrammingStateTextBased.fromRaw(program + "\n\n" + KnownDependencies.turtle.definition(Java).get, Java, KnownDependencies.libraries)
    assertEquals(state.toString, program)
    assert(state.availableDependencies.contains(KnownDependencies.turtle))
    val edited = ProgrammingStateTextBased.fromRaw(program + "\n\n" +
      KnownDependencies.turtle.definition(Java).get.replace("move(distance);", "move(2 * distance);"), Java, KnownDependencies.libraries)
    assertEquals(edited.toString, program, "a class is its library's by name: the current library replaces it")
    assert(edited.availableDependencies.contains(KnownDependencies.turtle))
  }

  test("Java's Turtle class names every method in camelCase, `goto` (reserved in Java) as setPosition, and the names read back") {
    val commands = "goto(10, 20)\nsetheading(90)\npensize(2)\nsetx(5)\nsety(xcor() + ycor())\nhideturtle()\nshowturtle()\npenup()\nleft(10)"
    val java = ProgrammingState.fromRaw(commands, Python, KnownDependencies.libraries).toJavaCode
    Seq("setPosition(10, 20)", "setHeading(90)", "penSize(2)", "setX(5)", "setY(Turtle.getX() + Turtle.getY())", "hideTurtle()", "showTurtle()", "penUp()", "turnLeft(10)")
      .foreach(call => assert(java.contains(s"Turtle.$call;"), java))
    assert(!java.contains("goto"), java)
    val methods = raw"public static \w+ (\w+)\(".r.findAllMatchIn(KnownDependencies.turtle.definition(Java).get).map(_.group(1)).toSet
    Seq("setheading", "pensize", "setx", "sety", "xcor", "ycor", "hideturtle", "showturtle").foreach(name => assert(!methods.contains(name), methods))
    val back = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toPythonCode
    Seq("goto(10, 20)", "setheading(90)", "pensize(2)", "setx(5)", "sety(turtle.xcor() + turtle.ycor())", "hideturtle()", "showturtle()").foreach(call => assert(back.contains(call), back))
  }

  test("the Java parser treats the generated Turtle class as its library, keeping program offsets") {
    val python = ProgrammingState.fromRaw("for _ in range(4):\n    forward(25)\n    right(90)\n", Python, KnownDependencies.libraries)
    val java = python.toJavaCode + "\n\n" + KnownDependencies.turtle.definition(Java).get
    val execution = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toBeExpression.programExecution
    assert(execution.completed, execution.status)
    assertEquals(execution.moduleCommands(BeModules.Turtle).map(command => command.name.universalInterpretation() -> command.args),
      List.fill(4)(List("forward" -> List(25.0), "right" -> List(90.0))).flatten)
    val broken = ProgrammingState.fromRaw(java.replace("Turtle.forward(25);", "Turtle.forwrd(25);"), Java, KnownDependencies.libraries).toBeExpression
    val unknown = broken.unknownDependency.getOrElse(fail("a misspelled library call is an unknown dependency"))
    assert(unknown.toString.contains("forwrd"), unknown)
  }

  test("a Java class named like a library is that library, whatever it holds") {
    val java = "class Turtle {\n    int x = 1;\n}\n\nclass Main {\n    public static void main(String[] args) {\n        Turtle.forward(10);\n    }\n}\n"
    val state = ProgrammingState.fromRaw(java, Java)
    assert(state.availableDependencies.contains(KnownDependencies.turtle), state.availableDependencies)
    assertEquals(userDefinitions(state).filter(_.toLowerCase.contains("turtle")), Set.empty[String])
    assert(state.toBeExpression.programExecution.completed)
  }

  test("text behind a URL needs a helper in Python and Java and the url reporter in Snap") {
    val python = ProgrammingState.fromRaw("page = fetch_text(\"https://example.org\")\nprint(page)", Python, KnownDependencies.libraries)
    assertEquals(intrinsics(python), Set(BeIntrinsic.FetchText, BeIntrinsic.Print))
    val printedPython = python.toBeExpression.toPythonCode
    assert(printedPython.contains("def fetch_text(url: str) -> str:"), printedPython)
    assert(printedPython.contains("urllib.request.urlopen(url)"), printedPython)
    assertEquals(userDefinitions(ProgrammingState.fromRaw(printedPython, Python, KnownDependencies.libraries)), Set.empty[String], "the helper is library code")
    val java = python.toJavaCode
    assert(!java.contains("class Web") && java.contains("Web.fetchText(\"https://example.org\")"), java)
    assert(python.toJavaState.availableDependencies.exists(dependency => dependency.definition(Java).exists(_.contains("class Web {"))),
      "the helper class is the program's dependency")
    assert(java.contains("System.out.println(page);"), java)
    // Main's start is global code, also when the text is read raw.
    assertEquals(python.toJavaState.toPythonCode, printedPython)
    assert(!ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toPythonCode.contains("class Main:"))
    val snap = python.toSnapXml
    assert(snap.contains("""<block s="reportURL">"""), snap)
    assert(snap.contains("""<block s="bubble">"""), snap)
    assertEquals(ProgrammingState.fromRaw(snap, SnapLanguage, KnownDependencies.libraries).toPythonCode.linesIterator.count(_.contains("fetch_text(")), 2)
  }

  test("standard output and the error stream convert to Python and to Snap's say and think bubbles") {
    val java = ProgrammingState.fromRaw(
      "public class Zeichnung {\n  public static void main(String[] args) {\n    System.out.println(\"hi!\");\n    System.err.println(\"oh!\");\n  }\n}", Java, KnownDependencies.libraries)
    assertEquals(intrinsics(java), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val python = java.toPythonCode
    assert(python.contains("print(\"hi!\")") && python.contains("print(\"oh!\", file=sys.stderr)"), python)
    assertEquals(intrinsics(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries)), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val snap = java.toSnapXml
    assert(snap.contains("""<block s="bubble"><l>hi!</l></block>"""), snap)
    assert(snap.contains("""<block s="doThink"><l>oh!</l></block>"""), snap)
    val back = ProgrammingState.fromRaw(snap, SnapLanguage, KnownDependencies.libraries)
    assertEquals(intrinsics(back), Set(BeIntrinsic.Print, BeIntrinsic.PrintErr))
    val printed = back.toJavaCode
    assert(printed.contains("System.out.println(\"hi!\");") && printed.contains("System.err.println(\"oh!\");"), printed)
  }

  test("an edited helper is an ordinary user function") {
    val edited = ProgrammingState.fromRaw("def fetch_text(url: str) -> str:\n    return url\nprint(fetch_text(\"x\"))", Python, KnownDependencies.libraries)
    assertEquals(userDefinitions(edited), Set("fetch_text"))
    assertEquals(intrinsics(edited), Set(BeIntrinsic.Print))
  }
}
