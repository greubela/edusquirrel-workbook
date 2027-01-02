package it.evadid.vm.conversion.writing

import it.evadid.vm.conversion.LanguageProfile
import it.evadid.vm.execution.StaticRuns.*

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.core.datastructures.language.AppLanguage.{English, German, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.code.errors.BeSingleLineComment
import it.evadid.vm.conversion.{ProgrammingStateConverter, StateConversion}
import it.evadid.vm.conversion.layer.PipelineLayer
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.intrinsics.SharedOperations
import it.evadid.vm.conversion.pythoncode.PythonWritingPatterns
import it.evadid.vm.conversion.snapcode.SnapWritingPatterns
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

/** Each writer's patterns: listed per language, applied as their own Writing steps, reported with a message in English
  * and German that students see after a switch ([[it.evadid.vm.conversion.layer.PipelineResult.notices]]), and kept
  * when the written text is read back.
  */
class WritingPatternsSpec extends FunSuite {
  private def converted(state: ProgrammingState, language: ProgrammingLanguage) = ProgrammingStateConverter.convertToLanguage(state, language)

  private def applied(state: ProgrammingState, language: ProgrammingLanguage): Vector[String] =
    converted(state, language).stepDiagnostics.filter(_.step.layer == PipelineLayer.Writing).flatMap(_.diagnostics).collect {
      case diagnostic if diagnostic.kind.isInstanceOf[DiagnosticKind.AppliedPattern] => diagnostic.message.getInLanguage(English)
    }

  test("each language lists its writing patterns, in order, all relevant, described in English and German") {
    def ids(language: ProgrammingLanguage) = ProgrammingStateConverter.writingPatterns(language).flatMap(_.patterns).map(_.id.value)

    assertEquals(ids(Java), Vector("java-printed-values-joined", "java-loop-variable-kept", "java-names-kept-apart", "java-untyped-as-object",
      "java-inherited-constructor-written", "java-positions-from-end", "java-turtle-done-left-out", "java-error-kinds"))
    assertEquals(ids(Python), Vector("python-overloads-renamed", "python-package-members-public", "python-class-visibility-dropped",
      "python-attribute-values-in-constructor", "python-error-kinds", "python-statements-in-main", "python-names-kept-apart"))
    assertEquals(ids(SnapLanguage), Vector("snap-turtle-done-left-out", "snap-comments-without-block", "snap-program-variables-start-with-value", "snap-positions-from-end"))
    val all = Seq(Java, Python, SnapLanguage).flatMap(ProgrammingStateConverter.writingPatterns)
    assert(all.forall(_.layer == PipelineLayer.Writing), all)
    all.flatMap(_.patterns).foreach { pattern =>
      assert(pattern.relevant, pattern)
      assertNotEquals(pattern.description.getInLanguage(German), pattern.description.getInLanguage(English), pattern.id)
    }
    // Each rewrite is a step of its writer, before the writing step; Java's writer reports its other changes itself.
    assertEquals(LanguageProfile.of(Python).flatMap(_.writer).get.written(English).steps.map(_.id.value),
      Vector("python-overloads-renamed", "python-package-members-public", "python-class-visibility-dropped",
        "python-attribute-values-in-constructor", "python-error-kinds", "be-to-python"))
    assertEquals(LanguageProfile.of(Java).flatMap(_.writer).get.written(English).steps.map(_.id.value), Vector("java-positions-from-end", "java-turtle-done-left-out", "java-error-kinds", "be-to-java"))
  }

  test("an attribute's value made for each object is assigned in the constructor, apart from a parameter of the name it uses") {
    val shelf = "class Shelf {\n    java.util.List<Integer> items = new java.util.ArrayList<>(java.util.List.of(Main.size));\n    int count;\n    Shelf(int size) {\n        size = size + 1;\n        count = size;\n    }\n}\n" +
      "class Main {\n    static int size = 7;\n    public static void main(String[] args) {\n        System.out.println(new Shelf(2).items.get(0));\n    }\n}"
    val python = ProgrammingState.fromRaw(shelf, Java).toPythonCode
    assert(python.contains("    items: list[int]\n\n    def __init__(self, size_2: int):\n        self.items = [size]\n        size_2 = size_2 + 1\n        self.count = size_2"), python)
  }

  test("a pattern without its subject changes nothing and reports nothing") {
    val python = ProgrammingState.fromRaw("x = 1\nprint(x)\n", Python)
    val plain = python.toBeExpression.expression
    (PythonWritingPatterns.rewrites ++ SnapWritingPatterns.all).foreach { pattern =>
      val rewritten = pattern.rewrite(plain, English)
      assert(rewritten.expression eq plain, pattern.id)
      assertEquals(rewritten.changes, Vector.empty, pattern.id)
    }
    assertEquals(applied(python, Java), Vector.empty, "Java's writer reports nothing either")
  }

  test("java-untyped-as-object: a parameter or result whose values agree on no type is written and reported as Object") {
    val python = ProgrammingState.fromRaw("def show(v):\n    print(v)\n\ndef pick(a):\n    if a:\n        return 1\n    return \"no\"\n\nshow(1)\nshow(\"one\")\nprint(pick(True))\n", Python)
    assertEquals(applied(python, Java), Vector("v has no single type; Java writes it as Object.", "pick() has no single type; Java writes it as Object."))
    assert(converted(python, Java).orThrow.toString.contains("static void show(Object v) {"), converted(python, Java).orThrow.toString)
  }

  test("java-printed-values-joined: Java joins printed values into one text, reported, and it stays one text") {
    val python = ProgrammingState.fromRaw("a = 1\nprint(a, \"b\")\n", Python)
    val java = converted(python, Java)
    assertEquals(applied(python, Java),
      Vector("Java prints one value per call: the 2 printed values are written as one text joined with spaces and stay so."))
    assert(java.orThrow.toString.contains("System.out.println(a + \" \" + \"b\");"), java.orThrow.toString)
    assertEquals(java.notices.map(_.message.getInLanguage(English)), applied(python, Java))
    assertEquals(applied(converted(java.orThrow, Python).orThrow, Java), Vector.empty, "read back, the program prints one text")
  }

  test("python-overloads-renamed: Python writes overloads under their own names, and they stay so") {
    val java = ProgrammingState.fromRaw("class Main {\n    static void draw(int size) {\n        System.out.println(size);\n    }\n\n" +
      "    static void draw() {\n        draw(5);\n    }\n\n    public static void main(String[] args) {\n        draw();\n    }\n}", Java)
    assertEquals(applied(java, Python),
      Vector("Python defines one function per name: the overload draw(size) is written as draw_1 and stays so."))
    val python = converted(java, Python).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assert(python.moduleTexts.head.contains("def draw_1(size: int):") && python.moduleTexts.head.contains("draw_1(5)"), python.moduleTexts.head)
    assertEquals(applied(python, Python), Vector.empty, "the written names need no renaming")
    assertEquals(python.toBeExpression.startupRun.stdout, java.toBeExpression.startupRun.stdout)
  }

  test("python-statements-in-main and the types Python writes: reported at the source that leaves them out, not again once written") {
    val source = "class Dog:\n    def __init__(self, name):\n        self.name = name\n\n" +
      "def twice(n):\n    return n * 2\n\nx = 1.5\nd = Dog(\"a\")\nprint(twice(3))\n"

    def rewritten(text: String) = StateConversion.rewritten(Python)(ProgrammingState.fromRaw(text, Python))

    val result = rewritten(source)
    val reported = result.diagnostics.collect {
      case diagnostic if diagnostic.kind.isInstanceOf[DiagnosticKind.AppliedPattern] =>
        (diagnostic.location.map(_.span.startLine), diagnostic.message.getInLanguage(English))
    }
    assertEquals(reported, Vector(
      Some(2) -> "def __init__ is written with the types of its parameters and result: name: str.",
      Some(5) -> "def twice is written with the types of its parameters and result: n: int, -> int.",
      // What inference typed is reported before what binding finds (the attribute).
      Some(8) -> "x is written with its type where it is first assigned: x: float.",
      Some(9) -> "d is written with its type where it is first assigned: d: Dog.",
      Some(3) -> "The attribute name of Dog is declared with its type at the top of the class: name: str.",
      None -> ("A Python program starts in def main(), which the module calls at its end: its 2 statement(s) outside definitions " +
        "are written there. The module variables they assign are declared above it: d: Dog.")))
    val written = result.orThrow.toString
    assert(written.contains("def main():\n    global d\n    d = Dog(\"a\")\n    print(twice(3))\nmain()"), written)
    assertEquals(rewritten(written).diagnostics.filter(_.kind.isInstanceOf[DiagnosticKind.AppliedPattern]), Vector.empty,
      "written back, the program holds its types and its main")
  }

  test("names-kept-apart: a name the target language uses itself gets an underscore there, reported; the program runs alike") {
    // A class Math is Java's own library class: `2 ** 3` stays java.lang.Math's power, `new` is a keyword.
    val python = ProgrammingState.fromRaw("class Math:\n    @staticmethod\n    def triple(x: int) -> int:\n        return 3 * x\n\n" +
      "new = 2\nprint(2 ** 3)\nprint(Math.triple(new))\n", Python)
    val java = converted(python, Java).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(java.moduleTexts.mkString("\n"), "class Math_ {\n    public static int triple(int x) {\n        return 3 * x;\n    }\n}\n\n" +
      "public class Main {\n    static int new_ = 2;\n\n    public static void main(String[] unusableArgs) {\n" +
      "        System.out.println((int) Math.pow(2, 3));\n        System.out.println(Math_.triple(new_));\n    }\n}")
    assertEquals(applied(python, Java), Vector(
      "Math is renamed to Math_, also where it is used, because it could otherwise hide the name Math of Java itself.",
      "new is renamed to new_, also where it is used, because new is a keyword in Java."))
    assertEquals(java.toBeExpression.startupRun.stdout, "8\n6\n")
    // Java's static methods print and len become Python functions, which would hide Python's own print and len.
    val javaSource = ProgrammingState.fromRaw("class Main {\n    static int len(String text) {\n        return 42;\n    }\n\n" +
      "    static void print(int x) {\n        System.out.println(x * 2);\n    }\n\n    public static void main(String[] args) {\n" +
      "        String s = \"abc\";\n        print(s.length());\n        System.out.println(len(s));\n    }\n}", Java)
    val written = converted(javaSource, Python).orThrow.asInstanceOf[ProgrammingStateTextBased]
    assertEquals(written.moduleTexts.mkString("\n"), "def len_(text: str) -> int:\n    return 42\ndef print_(x: int):\n    print(x * 2)\n" +
      "def main():\n    s: str = \"abc\"\n    print_(len(s))\n    print(len_(s))\nmain()")
    assertEquals(applied(javaSource, Python), Vector(
      "len is renamed to len_, also where it is used, because it could otherwise hide the name len of Python itself.",
      "print is renamed to print_, also where it is used, because it could otherwise hide the name print of Python itself."))
    assertEquals(written.toBeExpression.startupRun.stdout, "6\n42\n")
    // Read back, the underscore is dropped: only the language that needs it keeps the name apart.
    val back = converted(written, Java).orThrow.asInstanceOf[ProgrammingStateTextBased].moduleTexts.mkString("\n")
    assert(back.contains("public static int len(String text)") && back.contains("print(s.length());"), back)
  }

  test("names-kept-apart: every library name the text writers write unqualified is kept apart") {
    // A library's class (Turtle) is the program's own where it defines one.
    def library(language: ProgrammingLanguage) = SharedOperations.calls(language).map(_.head).filterNot { name =>
      KnownDependencies.all.exists(_.filesIn(language).exists(_.name == name))
    }.toSet

    Seq(Java, Python).foreach(language => assertEquals(library(language) -- SourceNames.libraryNames(language), Set.empty[String], language))
  }

  test("snap-comments-without-block: Snap leaves out each comment with no block after it, reported with its text") {
    val python = ProgrammingState.fromRaw("# count to two\nprint(1)\nprint(2)\n# done\n", Python)
    assertEquals(applied(python, SnapLanguage),
      Vector("Snap shows a comment on the block after it: the comment \"done\" has none and is not converted."))
    val snap = converted(python, SnapLanguage).orThrow
    assertEquals(snap.toBeExpression.expression.subtree.collect { case comment: BeSingleLineComment => comment.commentStr.getInLanguage(English).trim },
      Vector("count to two"))
    assertEquals(snap.toBeExpression.startupRun.stdout, "1\n2\n")
  }

  test("turtle-done-left-out: Python keeps the end of a turtle program, the other languages leave it out, reported") {
    val python = ProgrammingState.fromRaw("import turtle\nturtle.forward(10)\nturtle.mainloop()\n", Python, Set(KnownDependencies.turtle))
    assertEquals(python.toBeExpression.toPythonCode.linesIterator.map(_.trim).filter(_.startsWith("turtle.")).toSeq,
      Seq("turtle.forward(10)", "turtle.done()"))
    Seq(Java -> "Java", SnapLanguage -> "Snap!").foreach { (language, name) =>
      assertEquals(applied(python, language),
        Vector(s"In Python, turtle.done() keeps the window open. In $name the drawing stays by itself, so the command is left out."))
      assertEquals(converted(python, language).orThrow.toBeExpression.startupTurtleRun.completedCommands.size, 1)
    }
  }

  test("positions-from-end: a negative position that stays counts from the end; the other languages write it and report it") {
    val python = ProgrammingState.fromRaw(
      """def make() -> list[int]:
        |    return [1, 2, 3]
        |
        |grid = [[1, 2], [3, 4]]
        |xs = make()
        |n = 2
        |word = "ISBN"
        |print(make()[-1], grid[-1][-1], xs[-n], word[-n], xs[n - 1], word[-n + len(word)])
        |grid[0][-1] = 9
        |xs.insert(-1, 7)
        |xs.pop(-2)
        |print(grid, xs)
        |""".stripMargin, Python)
    assertEquals(python.toBeExpression.startupRun.stdout, "3 4 2 B 2 B\n[[1, 9], [3, 4]] [1, 2, 3]\n")

    def places(language: ProgrammingLanguage) = applied(python, language).filter(_.contains("position is negative")).map(_.takeWhile(_ != ':'))

    assertEquals(places(Java), Vector("make().get(-1)", "grid.get(grid.size() - 1).get(-1)", "xs.get(-n)", "String.valueOf(word.charAt(-n))",
      "grid.get(0).set(-1, 9)", "xs.add(-1, 7)"))
    assertEquals(places(SnapLanguage).take(3), Vector("make()[-1]", "grid[len(grid) - 1][-1]", "xs[-n]"))
  }

  test("the notice after a switch holds the writing patterns, not the reading patterns") {
    val python = ProgrammingState.fromRaw("x = 1\nx += 1\nprint(x, x)\n", Python)
    val java = converted(python, Java)
    assert(java.appliedPatterns.exists(_.patternId.value == "python-augmented-assignment"), java.appliedPatterns)
    assertEquals(java.notices.flatMap(_.kind match {
      case DiagnosticKind.AppliedPattern(pattern, _) => Some(pattern.value)
      case _ => None
    }), Vector("java-printed-values-joined"))
  }
}
