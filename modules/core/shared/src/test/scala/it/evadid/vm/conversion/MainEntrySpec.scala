package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures.drawing
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.english

/** A program's main methods as a pipeline fact ([[ProgrammingStateConverter.mainEntries]]) and runs started at a chosen
  * one ([[ProgrammingStateConverter.withEntry]]).
  */
class MainEntrySpec extends FunSuite {
  private val twoMains = "class First {\n    static int n = 1;\n\n    public static void main(String[] args) {\n        Turtle.forward(n);\n    }\n}\n\n" +
    "class Second {\n    static int m = 2;\n\n    static void helper() {\n        Turtle.forward(m);\n    }\n\n" +
    "    public static void main(String[] args) {\n        helper();\n    }\n}"

  private def textState(text: String, language: AppLanguage.ProgrammingLanguage): ProgrammingStateTextBased =
    ProgrammingStateTextBased.fromRaw(text, language, KnownDependencies.libraries)

  private def startedAt(state: ProgrammingStateTextBased, main: StructurePath) =
    ProgrammingStateConverter.withEntry(ProgrammingStateConverter.reading(state).orThrow, main)

  private def mains(text: String, language: AppLanguage.ProgrammingLanguage): Vector[MainEntry] =
    ProgrammingStateConverter.mainEntries(textState(text, language)).orThrow

  private def path(definitions: (StructureType, String, Option[Vector[String]])*): StructurePath =
    StructurePath(definitions.map((kind, name, parameters) => StructureDefinition(kind, name, parameters)).toVector)

  private def javaMain(owner: String) =
    path((StructureType.Class, owner, None), (StructureType.Function, "main", Some(Vector("String[]"))))

  test("Java: each class's static main(String[]) in source order, with its definition's path and span") {
    val found = mains(twoMains, Java)
    assertEquals(found.map(_.path), Vector(javaMain("First"), javaMain("Second")))
    assertEquals(found.map(_.owner.label), Vector("First", "Second"))
    found.foreach(entry => assert(entry.span.text(twoMains).startsWith("public static void main(String[] args) {"), entry.span.text(twoMains)))
    val definitions = ProgrammingStateConverter.definitionPaths(textState(twoMains, Java)).orThrow
    assertEquals(found.map(entry => definitions(entry.module)._2.find(_.path == entry.path).map(_.span)), found.map(entry => Some(entry.span)))
  }

  test("Java: an annotated main's span starts at its signature, after its annotations, as Python's starts after decorators") {
    val annotated = "class Main {\n    @SuppressWarnings(\"unused\")\n    @Deprecated // old\n    public static void main(String[] args) {\n" +
      "        Turtle.forward(1);\n    }\n}"
    val Vector(found) = mains(annotated, Java): @unchecked
    assertEquals(found.path, javaMain("Main"))
    assertEquals(found.span.startLine, 4, "the flag's line is the signature's")
    assert(found.span.text(annotated).startsWith("public static void main(String[] args) {"), found.span.text(annotated))
    val definition = ProgrammingStateConverter.definitionPaths(textState(annotated, Java)).orThrow(found.module)._2.find(_.path == found.path).get.span
    assertEquals((definition.startLine, definition.end), (2, found.span.end), "the definition keeps its annotations")
    val inline = "class Main {\n    @Deprecated public static void main(String[] args) {\n    }\n}"
    assert(mains(inline, Java).head.span.text(inline).startsWith("public static"), "an annotation on the signature's line")
  }

  test("Java: an instance main never counts, a static parameterless one does; loose code and library classes have none") {
    assertEquals(mains("class Main {\n    void main() {\n        Turtle.forward(1);\n    }\n}", Java), Vector.empty)
    assertEquals(mains("class Main {\n    static void main() {\n        Turtle.forward(1);\n    }\n}", Java).map(_.path),
      Vector(path((StructureType.Class, "Main", None), (StructureType.Function, "main", Some(Vector.empty)))))
    assertEquals(mains("Turtle.forward(1);", Java), Vector.empty)
  }

  test("Python: the function its module code starts, also behind a main guard or as a class's main; at most one") {
    val module = path((StructureType.Module, "__main__", None), (StructureType.Function, "main", None))
    assertEquals(mains("def main():\n    print(1)\n\nmain()\n", Python).map(_.path), Vector(module))
    assertEquals(mains("def main():\n    print(1)\n\nif __name__ == \"__main__\":\n    main()\n", Python).map(_.path), Vector(module))
    val started = "class Main:\n    @staticmethod\n    def main():\n        print(1)\n\nclass Other:\n    @staticmethod\n    def main():\n        print(2)\n\nMain.main()\n"
    assertEquals(mains(started, Python).map(_.path), Vector(path((StructureType.Class, "Main", None), (StructureType.Function, "main", None))))
    assert(mains(started, Python).head.span.text(started).startsWith("    def main():\n        print(1)"), "the span starts at def, after the decorator")
    assertEquals(mains(started, Python).head.span.startLine, 3)
    assertEquals(mains("def main():\n    print(1)\n", Python).map(entry => (entry.path, entry.called)), Vector((module, false)),
      "a main the module code never calls is one, which runs call")
    assertEquals(mains("def main():\n    print(1)\n\nmain()\nprint(2)\n", Python), Vector.empty, "not the start")
    assertEquals(mains("def main(n):\n    print(n)\n", Python), Vector.empty, "an uncalled main needs no parameters")
    assertEquals(mains("def main():\n    print(1)\n\nhandler = main\n", Python), Vector.empty, "module code naming main decides when it runs")
    assertEquals(mains("print(1)\n", Python), Vector.empty)
  }

  test("a run starts at the chosen main: startup calls its function last, the others do not run") {
    val program = textState(twoMains, Java)
    assertEquals(drawing(ProgrammingStateConverter.toBeExpression(program).orThrow), List(TurtleCommand.Forward(1.0)), "by default the first one")
    assertEquals(startedAt(program, javaMain("First")).orThrow, ProgrammingStateConverter.toBeExpression(program).orThrow)
    val second = startedAt(program, javaMain("Second")).orThrow
    assertEquals(drawing(second), List(TurtleCommand.Forward(2.0)))
    val python = ProgrammingStateTextBased.of(second, Python).moduleTexts.head
    assert(python.trim.endsWith("main2()") && !python.linesIterator.contains("main()"), python)
    val missing = startedAt(program, javaMain("Third"))
    assertEquals(missing.failure.map(_.english), Some("The program has no main method Third.main(String[])."))
    val pythonProgram = textState("def main():\n    print(1)\n\nmain()\n", Python)
    assertEquals(startedAt(pythonProgram, mains("def main():\n    print(1)\n\nmain()\n", Python).head.path).orThrow,
      ProgrammingStateConverter.toBeExpression(pythonProgram).orThrow, "Python's only main is its start")
  }

  test("a first class overloading main runs its start by default, not when a later main is chosen") {
    val overloaded = "class First {\n    static void main(int n) {\n        Turtle.forward(n);\n    }\n\n" +
      "    public static void main(String[] args) {\n        main(1);\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n        Turtle.forward(2);\n    }\n}"
    val program = textState(overloaded, Java)
    assertEquals(mains(overloaded, Java).map(_.path), Vector(javaMain("First"), javaMain("Second")))
    assertEquals(drawing(ProgrammingStateConverter.toBeExpression(program).orThrow), List(TurtleCommand.Forward(1.0)))
    assertEquals(drawing(startedAt(program, javaMain("First")).orThrow), List(TurtleCommand.Forward(1.0)))
    assertEquals(drawing(startedAt(program, javaMain("Second")).orThrow), List(TurtleCommand.Forward(2.0)))
    val single = "class Main {\n    static void main(int n) {\n        Turtle.forward(n);\n    }\n\n" +
      "    public static void main(String[] args) {\n        main(3);\n    }\n}"
    val python = ProgrammingStateTextBased.of(ProgrammingStateConverter.toBeExpression(textState(single, Java)).orThrow, Python).moduleTexts.head
    assert(python.trim.endsWith("main(3)") && !python.contains("main1"), s"a single class keeps its start as startup code: $python")
  }

  test("the analysis of a chosen main draws and runs that main; Python runs as written") {
    val state = ProgrammingStateTextBased.fromRaw(twoMains, Java, KnownDependencies.libraries)
    val chosen = ProgramAnalysis.of(state, ProgramEntry.Startup(Some(javaMain("Second"))))
    assertEquals(chosen.drawing, Right(List(TurtleCommand.Forward(2.0))))
    assert(chosen.python.map(_.map(_.text).mkString).toOption.exists(_.trim.endsWith("main2()")), chosen.python.map(_.map(_.text).mkString).toString)
    assertEquals(ProgramAnalysis.of(state).drawing, Right(List(TurtleCommand.Forward(1.0))))
    assertEquals(chosen.mains, mains(twoMains, Java), "the analysis lists every main method, whichever runs")
    assert(ProgramAnalysis.of(state, ProgramEntry.Startup(Some(javaMain("Third")))).python.isLeft)
    val python = ProgrammingStateTextBased.fromRaw("def main():\n    print(1)\n\nmain()\n", Python, KnownDependencies.libraries)
    assertEquals(ProgramAnalysis.of(python, ProgramEntry.Startup(Some(path((StructureType.Module, "__main__", None), (StructureType.Function, "main", None))))).python.map(_.map(_.text).mkString),
      Right(python.moduleTexts.head))
    assert(ProgramAnalysis.of(python, ProgramEntry.Startup(Some(javaMain("Main")))).python.isLeft)
    assertEquals(ProgramAnalysis.of(python).mains.map(_.path), Vector(path((StructureType.Module, "__main__", None), (StructureType.Function, "main", None))))
    assertEquals(ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw("class {", Java)).mains, Vector.empty, "text that does not parse has none")
    val uncalledText = "import turtle\n\ndef main():\n    turtle.forward(3)\n    print(1)\n\nprint(0)\n"
    val uncalled = ProgramAnalysis.of(ProgrammingStateTextBased.fromRaw(uncalledText, Python, KnownDependencies.libraries))
    assertEquals(uncalled.python.map(_.map(_.text).mkString), Right(uncalledText + "main()\n"), "a main the program does not call runs after the module code")
    assertEquals(uncalled.drawing, Right(List(TurtleCommand.Forward(3.0))))
  }
}
