package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.compilation.java.turtle.JavaTurtleCompiler
import it.evadid.vm.simulation.java.JavaTurtleInterpreter
import munit.FunSuite

class DependencySpec extends FunSuite {
  private def nodes(state: ProgrammingState) = state.toBeExpression.expression.subtree
  private def intrinsics(state: ProgrammingState) = nodes(state).collect { case call: BeFunctionCall => call.funcDef.intrinsic }.flatten.toSet
  private def userDefinitions(state: ProgrammingState) = nodes(state).collect {
    case definition: BeDefineClass => definition.name.universalInterpretation()
    case definition: BeDefineFunction if definition.functionTypeInfo.isNamed.nonEmpty && definition.intrinsic.isEmpty &&
        definition.functionTypeInfo.funcType == BeDefineFunction.Function => definition.functionTypeInfo.displayName.universalInterpretation()
  }.toSet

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
    val java = python.toJavaCode
    assert(java.contains("class Turtle {"), java)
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

  test("turtle methods whose name is reserved in Java use a turtle alias that reads back") {
    val python = ProgrammingState.fromRaw("goto(10, 20)\nforward(5)", Python)
    val java = python.toJavaCode
    assert(java.contains("Turtle.setPosition(10, 20);"), java)
    assert(!java.contains("goto"), java)
    assert(ProgrammingState.fromRaw(java, Java).toPythonCode.contains("turtle.goto(10, 20)"))
  }

  test("the checked Java runner treats the generated Turtle class as its library, keeping program offsets") {
    val python = ProgrammingState.fromRaw("for _ in range(4):\n    forward(25)\n    right(90)\n", Python)
    val java = python.toJavaCode
    assert(java.contains("class Turtle {"), java)
    val compiled = JavaTurtleCompiler.compile(java).fold(problem => fail(s"$problem\n$java"), identity)
    val execution = JavaTurtleInterpreter.execute(compiled)
    assertEquals(execution.status, JavaTurtleInterpreter.Status.Completed)
    assertEquals(execution.commands.map(command => command.command.toString -> command.value),
      Vector.fill(4)(Vector("Forward" -> 25.0, "TurnRight" -> 90.0)).flatten)
    val broken = java.replace("Turtle.forward(25);", "Turtle.forward(025);")
    val problem = JavaTurtleCompiler.compile(broken).swap.getOrElse(fail("a leading zero must be reported"))
    assertEquals(problem.range.map(range => broken.substring(range.start, range.end)), Some("025"))
  }

  test("a changed library class is the user's own class and keeps the existing name conflict check") {
    val java = ProgrammingState.fromRaw("forward(100)", Python).toJavaCode.replace("move(distance);", "move(2 * distance);")
    intercept[Exception](ProgrammingState.fromRaw(java, Java).toBeExpression)
  }

  test("text behind a URL needs a helper in Python and Java and the url reporter in Snap") {
    val python = ProgrammingState.fromRaw("page = fetch_text(\"https://example.org\")\nprint(page)", Python)
    assertEquals(intrinsics(python), Set(BeIntrinsic.FetchText, BeIntrinsic.Print))
    val printedPython = python.toBeExpression.toPythonCode
    assert(printedPython.contains("def fetch_text(url: str) -> str:"), printedPython)
    assert(printedPython.contains("urllib.request.urlopen(url)"), printedPython)
    assertEquals(userDefinitions(ProgrammingState.fromRaw(printedPython, Python)), Set.empty[String], "the helper is library code")
    val java = python.toJavaCode
    assert(java.contains("class Web {") && java.contains("Web.fetchText(\"https://example.org\")"), java)
    assert(java.contains("System.out.println(page);"), java)
    assertEquals(ProgrammingState.fromRaw(java, Java).toPythonCode, printedPython)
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
