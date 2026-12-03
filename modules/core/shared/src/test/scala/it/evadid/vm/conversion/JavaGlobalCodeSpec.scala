package it.evadid.vm.conversion

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.usage.{BeCallTarget, BeFunctionCall}
import it.evadid.vm.conversion.printing.{EntryFunction, StaticClassModule}
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** A Java class with a start holds global code ([[it.evadid.vm.conversion.javacode.MoveMainMethodsToGlobalCode]]): its
  * static members are the program's variables and functions, its `main` the entry function.
  */
class JavaGlobalCodeSpec extends FunSuite {
  private val classText =
    """class Main {
      |    static int count = 3;
      |
      |    static int twice(int n) {
      |        return 2 * n;
      |    }
      |
      |    public static void main(String[] unusableArgs) {
      |        int y = twice(count);
      |        count = count + 1;
      |        Turtle.forward(y + count);
      |    }
      |}""".stripMargin
  private val python = ProgrammingState.fromRaw("from turtle import *\n\ncount: int = 3\n\ndef twice(n: int) -> int:\n    return 2 * n\n\n" +
    "def main():\n    global count\n    y: int = twice(count)\n    count = count + 1\n    forward(y + count)\n\nmain()\n", Python, KnownDependencies.libraries)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    // From the expression: Java's notice that int overflow is not kept does not count here.
    val result = state.toBeExpression.convertToLanguage(language)
    assert(!result.losesFunctionality, s"$language: ${result.messages}")
    result.toOption.getOrElse(fail(s"no $language state: ${result.messages}"))
  }
  private def drawing(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)
  private def program(state: ProgrammingState) = state.toBeExpression.expression.asInstanceOf[BeStartProgram]
  private def parsed(java: String) = SourceParsing.parse(java, SourceLanguage.Java).parsed(KnownDependencies.libraries).fold(error => throw error, _.expression.expression)
    .asInstanceOf[BeStartProgram]

  test("a class's start, static fields and static methods are global code, with main as the entry function") {
    val start = program(ProgrammingStateInternalRepresentation.fromRaw(classText, Java, KnownDependencies.libraries))
    assertEquals(EntryFunction.entryClass(start), None)
    assert(EntryFunction.of(start).nonEmpty)
    assert(!start.subtree.exists(_.isInstanceOf[BeDefineClass]), start.toString)
    assertEquals(drawing(ProgrammingStateInternalRepresentation.fromRaw(classText, Java, KnownDependencies.libraries)), List(10.0))
  }

  test("Java prints global code as Main, and every language keeps the program") {
    val raw = ProgrammingStateInternalRepresentation.fromRaw(classText, Java, KnownDependencies.libraries)
    assertEquals(ProgrammingStateInternalRepresentation.of(raw.toBeExpression, Java).toString, classText)
    for language <- Seq(Python, SnapLanguage, Java) do {
      val back = converted(converted(raw, language), Java)
      assertEquals(back.toString, classText, s"via $language")
      assertEquals(drawing(back), drawing(raw), s"via $language")
    }
    assert(!converted(raw, Python).toString.contains("class Main"), converted(raw, Python).toString)
    assertEquals(drawing(converted(python, Java)), drawing(python))
  }

  test("references through the class name global code; a hidden field keeps no shared form") {
    assertEquals(drawing(ProgrammingState.fromRaw("class Main {\n    static int n = 7;\n    static void draw(int size) {\n" +
      "        Turtle.forward(Main.n + size);\n    }\n\n    public static void main(String[] args) {\n        Main.draw(1);\n    }\n}", Java, KnownDependencies.libraries)), List(8.0))
    val hidden = SourceParsing.parse("class Main {\n    static int n = 7;\n    static void draw(int n) {\n        Turtle.forward(Main.n + n);\n    }\n\n" +
      "    public static void main(String[] args) {\n        draw(1);\n    }\n}", SourceLanguage.Java).parsed(KnownDependencies.libraries).fold(error => throw error, _.expression.expression)
    assert(hidden.subtree.exists {
      case part: it.evadid.vm.code.errors.BeExpressionUnsupported => part.originalSource == "Main.n" && part.reason.contains("hides a module field")
      case _ => false
    }, hidden.toString)
  }

  test("instance members beside the start are unsupported members of the module; an empty start is the empty program") {
    val mixed = parsed("class Main {\n    double size = 1;\n    public static void main(String[] args) {\n        Turtle.forward(1);\n    }\n}")
    assert(!mixed.subtree.exists(_.isInstanceOf[BeDefineClass]), mixed.toString)
    assert(mixed.subtree.exists {
      case part: it.evadid.vm.code.errors.BeExpressionUnsupported => part.originalSource == "double size = 1;"
      case _ => false
    }, mixed.toString)
    assertEquals(parsed("class Main {\n    public static void main(String[] args) {\n    }\n}\n"), parsed(""))
  }

  test("several classes with a start: the first one runs, later ones are uncalled functions") {
    val java = "class First {\n    public static void main(String[] args) {\n        Turtle.forward(1);\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n        Turtle.forward(2);\n    }\n}"
    val state = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries)
    assertEquals(drawing(state), List(1.0))
    assertEquals(state.derivations.javaSource.entryClasses, Vector("First", "Second"))
    assert(program(state).startSequence.get.body.exists {
      case definition: BeDefineFunction => definition.functionTypeInfo.displayName.universalInterpretation() == "main2"
      case _ => false
    }, program(state).toString)
    val notes = it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.startNotes(state)
    assertEquals(notes.map(_.message), Seq("Several main methods were found (in First, Second); only First.main was run.\n"))
    assertEquals(it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.startNotes(ProgrammingState.fromRaw(classText, Java, KnownDependencies.libraries)), Nil)
  }

  test("the pattern moves the class with the start to global code") {
    import it.evadid.vm.conversion.layer.Program
    import it.evadid.vm.conversion.javacode.{JavaProgramParser, MoveMainMethodsToGlobalCode}
    val original = Program(classDefinitions = Vector(JavaProgramParser.parseModule(it.evadid.vm.conversion.javacode.JavaFrontend.module, classText)))
    val pattern = MoveMainMethodsToGlobalCode[it.evadid.vm.conversion.layer.Phase.Parsed](Map(it.evadid.vm.conversion.javacode.JavaFrontend.module -> classText))
    val (moved, info) = pattern.applyTo(original)
    assert(info.nonEmpty)
    assertEquals(moved.globalCode.size, 1)
    def classes(program: Program[it.evadid.vm.conversion.javacode.JavaCompilationUnit[?]]) =
      program.classDefinitions.flatMap(_.statements).collect { case owner: it.evadid.vm.conversion.javacode.JavaClassDef[?] => owner.name }
    assertEquals(classes(original), Vector("Main"))
    assertEquals(classes(moved), Vector.empty)
  }

  test("a static field read through a list method keeps its meaning") {
    val java = ProgrammingState.fromRaw("import java.util.ArrayList;\nimport java.util.List;\n\nclass Main {\n    static List<Integer> items = new ArrayList<>(List.of(1, 2));\n\n" +
      "    public static void main(String[] unusableArgs) {\n        items.add(3);\n        Turtle.forward(items.size());\n    }\n}", Java, KnownDependencies.libraries)
    assertEquals(drawing(java), List(3.0))
    assert(converted(java, Python).toString.contains("items.append(3)"), converted(java, Python).toString)
  }
}
