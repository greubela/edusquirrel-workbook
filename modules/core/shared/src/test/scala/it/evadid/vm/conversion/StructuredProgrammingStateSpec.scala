package it.evadid.vm.conversion

import it.evadid.vm.state.ProgramFixtures.{convertedAllowingLoss, distances, drawing}
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.state.*
import it.evadid.vm.code.defining.{BeDefineClass}
import it.evadid.vm.code.others.{BeStartProgram}
import munit.FunSuite
import upickle.default.*
import it.evadid.vm.conversion.printing.EntryFunction
import it.evadid.workbook.abstractions.InteractionFormat

class StructuredProgrammingStateSpec extends FunSuite {
  private def reference(state: ProgrammingState) =
    InteractionFormat.referenceOf(InteractionFormat.ProgrammingExerciseFormat, state)

  private def name(value: String) = BeEntityName.fromCodeString(value)

  private val python =
    """from turtle import *
      |x = 100
      |def doSomething():
      |    forward(20)
      |    forward(20)
      |    forward(20)
      |def main():
      |    doSomething()
      |    forward(x)
      |main()
      |""".stripMargin
  private val java =
    """class Main {
      | static int x = 100;
      | static void doSomething() { Turtle.forward(20); Turtle.forward(20); Turtle.forward(20); }
      | static void main(String[] unusableArgs) { doSomething(); Turtle.forward(x); }
      |}
      |""".stripMargin

  private val languages = Seq(SnapLanguage, Python, Java)

  private def assertEmptyIn(state: ProgrammingState, language: ProgrammingLanguage, clue: String): Unit = language match {
    case SnapLanguage =>
      val xml = state.toSnapXml
      assertEquals("<script\\b".r.findAllIn(xml).size, 1, s"$clue: one script")
      assertEquals("""<block s="([^"]+)"""".r.findAllMatchIn(xml).map(_.group(1)).toList, List("receiveGo"), s"$clue: only the green flag")
    case Python =>
      assertEquals(state.toPythonState.toString, "import turtle\nimport web\n\ndef main():\n    pass\nmain()", clue)
    case Java =>
      val classes = state.toJavaState.definedClasses
      assertEquals(classes.keySet, Set(name("Main")), clue)
      assertEquals(ProgrammingStateConverter.source(classes(name("Main")), Java).declarations.classes.head.members.map(_.code.replaceAll("\\s+", " ")),
        Vector("public static void main(String[] unusableArgs) { }"), clue)
    case other => fail(s"unexpected language $other")
  }

  test("an empty raw source is a green flag in Snap, its libraries' imports and a called main with pass in Python and a static main in Java, across all conversions") {
    def isEmpty(state: ProgrammingState) = state.toBeExpression.expression match {
      case BeStartProgram(Some(sequence)) => sequence.body.isEmpty
      case BeStartProgram(None) => true
      case _ => false
    }

    languages.foreach { origin =>
      val raw = ProgrammingState.fromRaw("", origin, KnownDependencies.libraries)
      assert(isEmpty(raw), s"raw empty $origin")
      // Every conversion chain of length three, starting from the empty raw source.
      for (first <- languages; second <- languages; third <- languages) {
        val chain = Seq(first, second, third).scanLeft(raw: ProgrammingState)(convertedAllowingLoss).tail
        chain.zip(Seq(first, second, third)).foreach { (state, language) =>
          val clue = s"raw $origin -> $first -> $second -> $third, at $language"
          assertEmptyIn(state, language, clue)
          assert(isEmpty(state), s"$clue: ${state.toBeExpression}")
          assertEquals(drawing(state), Nil, clue)
        }
      }
    }
    // An exercise's empty Snap start, switched to Python, offers its libraries.
    assert(ProgrammingState.fromRaw("", Python, Set(KnownDependencies.turtle)).toSnapStructured.toPythonState.toString.startsWith("import turtle\n"))
    // The generated representations parse back as written.
    assertEquals(ProgramFixtures.python(ProgramFixtures.python("").toString), ProgramFixtures.python(""))
    assertEquals(ProgramFixtures.java(ProgrammingStateTextBased.fromRaw("", Java).toString), ProgramFixtures.java(""))
    assert(isEmpty(ProgramFixtures.python("def main():\n    pass\n\nmain()")), "a hand-written entry point is read the same way")
  }

  test("Python's called main idiom is the program's entry function, which keeps its locals; a script is module code") {
    val idiom = ProgramFixtures.python("from turtle import *\n\nx = 100\ndef main():\n    y = x\n    forward(y)\n\nmain()")
    val entry = idiom.toBeExpression.expression match {
      case start: BeStartProgram => EntryFunction.of(start)
      case _ => None
    }
    assertEquals(entry.map(_.body.body.size), Some(2), "main's body, with its local y, stays the entry function's")
    assertEquals(distances(idiom), distances(ProgramFixtures.python("from turtle import *\n\nx = 100\nforward(x)")))
    val helper = ProgramFixtures.python("from turtle import *\n\ndef main():\n    forward(1)\n\nmain()\nmain()")
    assertNotEquals(helper.toBeExpression, ProgramFixtures.python("from turtle import *\n\nforward(1)\nforward(1)").toBeExpression,
      "a main called twice stays an ordinary function")
  }

  test("Python's top-level classes are its owners; nested classes stay where they are written") {
    val state = ProgramFixtures.python(
      """from turtle import *
        |
        |x = 1
        |def build():
        |    class Nested:
        |        def hello(self):
        |            print('hello')
        |class Other:
        |    pass
        |forward(x)
        |""".stripMargin)
    assertEquals(state.definedClasses.keySet, Set(name("Other")))
    assert(state.mainScript.contains("class Nested:"), state.mainScript)
    assert(state.toString.indexOf("x = 1") < state.toString.indexOf("class Other"), "the text stays as written")
    assertEquals(ProgramFixtures.python(state.toString), state)
  }

  test("Python preparation preserves internal whitespace and is idempotent, including unfinished blocks") {
    for newline <- Seq("\n", "\r\n") do {
      val code = Seq("import turtle", "", "", "def main():", "    turtle.forward(1)", "    if True:", "        ").mkString(newline)
      val prepared = ProgramFixtures.python(code)
      assertEquals(prepared.toString, code.take(code.lastIndexOf(newline + "    if True:")) +
        newline + "    if True:" + newline + "        pass")
      assertEquals(ProgramFixtures.python(prepared.toString), prepared)
      val complete = Seq("import turtle", "", "", "def main():", "    turtle.forward(1)").mkString(newline)
      assertEquals(ProgramFixtures.python(complete).toString, complete)
    }
  }

  test("Java's top-level classes are its owners, keeping nested classes and unfinished bodies") {
    val state = ProgramFixtures.java("class Outer { void f() { class Inner { Object data; } } }")
    assertEquals(state.definedClasses.keySet, Set(name("Outer")))
    assert(state.definedClasses(name("Outer")).contains("class Inner"))
    val draft = "class Main { static void main(String[] args) { Turtle.forward(\n\t "
    assertEquals(ProgramFixtures.java(draft).toString, draft.trim)
    assertEquals(ProgramFixtures.java(draft).definedClasses.keySet, Set(name("Main")))
  }

  test("duplicate classes join one owner, so nothing of the text is lost") {
    val python = ProgramFixtures.python("class A:\n    x = 1\nclass A:\n    x = 2")
    assertEquals(python.definedClasses.keySet, Set(name("A")))
    assert(python.definedClasses(name("A")).contains("x = 1") && python.definedClasses(name("A")).contains("x = 2"))
    val java = ProgramFixtures.java("class A { int x = 1; } class A { int x = 2; }")
    assertEquals(java.definedClasses.keySet, Set(name("A")))
    assert(java.definedClasses(name("A")).contains("x = 1") && java.definedClasses(name("A")).contains("x = 2"))
  }

  test("class words inside strings, multiline strings and comments are not definitions") {
    val py = ProgramFixtures.python("text = '''\nclass Fake:\n    pass\n'''\n# class Nope:\nclass Real:\n    pass")
    assertEquals(py.definedClasses.keySet, Set(name("Real")))
    val j = ProgramFixtures.java("// class Gone {}\nclass Real { String text = \"class Fake {}\"; /* class Nope {} */ }")
    assertEquals(j.definedClasses.keySet, Set(name("Real")))
  }

  test("structured states read unfinished code through the pipeline's first step") {
    // Unclosed strings, comments and blocks run to the end instead of failing.
    assertEquals(ProgramFixtures.java("class Open { void draw() { Turtle.forward(\"x").definedClasses.keySet, Set(name("Open")))
    assertEquals(ProgramFixtures.python("def f(a,\n      b):\n    return (a +\n  b)\nx = 1").mainScript.linesIterator.next(), "def f(a,")
  }

  test("loose Java code is a snippet of main: methods become static Main members, declarations locals of main") {
    val loose = "int y = 100; static int x = 100; void draw() { Turtle.forward(x); } draw(); Turtle.forward(y);"
    val state = ProgramFixtures.java(loose)
    assertEquals(state.toString, loose, "the text stays as written")
    assertEquals(state.definedClasses.keySet, Set(name("Main")))
    assertEquals(distances(state), List(100.0, 100.0))
    val written = ProgrammingStateTextBased.of(state.toBeExpression, Java).toString
    assert(written.contains("static void draw()") && written.contains("static void main(String[] unusableArgs)"), written)
    assert(written.contains("int y = 100;") && !written.contains("static int y"), written)
  }

  test("the requested Python example becomes a complete Java class with static globals and helpers") {
    val result = ProgramFixtures.python(python).toJavaState
    // The turtle library is a dependency of the program, not one of its classes.
    assertEquals(result.definedClasses.keySet, Set(name("Main")))
    assert(result.availableDependencies.contains(KnownDependencies.turtle))
    assertEquals(distances(result), distances(ProgramFixtures.python(python)))
    assert(result.toString.contains("static int x = 100;"), "a Python global is a static field: " + result.toString)
    assert(result.toString.contains("static void main(String[] unusableArgs)"), result.toString)
    assertEquals(distances(result), List(20.0, 20.0, 20.0, 100.0))
  }

  test("raw Java's static Main becomes Python module code") {
    val raw = ProgramFixtures.java(java)
    val result = raw.toPythonState
    assertEquals(result.definedClasses, Map.empty)
    assert(result.mainScript.contains("def do_something("), result.mainScript)
    assert(result.mainScript.trim.endsWith("def main():\n    do_something()\n    turtle.forward(x)\nmain()"), result.mainScript)
    assertEquals(distances(result), List(20.0, 20.0, 20.0, 100.0))
    assertEquals(distances(result.toJavaState.toPythonState), distances(result))
  }

  test("a class with static and instance members keeps both: static fields are the class's own variables") {
    val source = ProgramFixtures.java("class Shape { int distance = 10; static int angle = 90; Shape() { Turtle.forward(5); } void draw() { Turtle.forward(20); } }")
    val python = source.toPythonState.toString
    assert(python.contains("class Shape:") && python.contains("    angle: ClassVar[int] = 90") && python.contains("    distance: int = 10"), python)
    val shape = source.toBeExpression.expression.subtree.collectFirst { case owner: BeDefineClass => owner }.get
    assertEquals(shape.staticAttributes.map(_.signature.name.universalInterpretation()), List("angle"))
    assertEquals(shape.attributes.map(_.signature.name.universalInterpretation()), List("distance"))
  }

  test("ordinary Python classes are retained in Java and precede startup in BeExpression") {
    val state = ProgramFixtures.python("from turtle import *\n\nclass Shape:\n    def draw(self, n: float):\n        forward(n)\n\nx = 100\nforward(x)")
    val java = state.toJavaState
    assert(java.definedClasses.contains(name("Shape")))
    assert(java.toString.contains("class Main"))
    val expression = state.toBeExpression.expression.asInstanceOf[BeStartProgram]
    assert(expression.startSequence.get.body.head.isInstanceOf[BeDefineClass])
    assertEquals(distances(state), List(100.0))
  }

  test("Snap export rejects unsupported classes rather than dropping them") {
    val state = ProgramFixtures.python("from turtle import *\n\nclass Shape:\n    pass\n\nforward(10)")
    val before = state.toString
    intercept[IllegalArgumentException](state.toSnapXml)
    assertEquals(state.toString, before)
  }

  test("Snap project variables, custom blocks and flag startup survive structured round trips") {
    val snap = ProgramFixtures.python(python).toSnapStructured
    val restored = snap.toPythonState
    assert(restored.mainScript.contains("100"), restored.toString)
    assert(restored.mainScript.contains("def main("))
    assertEquals(distances(restored), List(20.0, 20.0, 20.0, 100.0))
    assertEquals(distances(restored.toJavaState.toPythonState.toSnapStructured.toPythonState), distances(restored))
    val repeated = (1 to 3).foldLeft(snap)((state, _) => state.toPythonState.toJavaState.toPythonState.toSnapStructured)

    def setVariableBlocks(xml: String) = SourceParsing.snap(xml).syntax.toOption.get
      .root.descendants.count(_.element.attribute("s").contains("doSetVar"))

    assertEquals(setVariableBlocks(repeated.toSnapXml), setVariableBlocks(snap.toSnapXml))
    assertEquals(distances(repeated), distances(restored))
  }

  test("both structured states have current JSON and MessagePack programming-state codecs") {
    val values: List[ProgrammingState] = List(ProgramFixtures.java(java), ProgramFixtures.python(python))
    values.foreach { value =>
      assertEquals(read[ProgrammingState](write(value)), value)
      assertEquals(readBinary[ProgrammingState](writeBinary(value)), value)
      assertEquals(reference(read[ProgrammingState](write(value))), reference(value))
    }
    assertEquals(ProgrammingStateConverter.convertToLanguage(values.head, Python).toOption.get, values.head.toPythonState)
    assertEquals(ProgrammingStateConverter.convertToLanguage(values.last, Java).toOption.get, values.last.toJavaState)
  }

  test("module assignments stay executable statements: Java updates the static field, Snap keeps each value") {
    val state = ProgramFixtures.python("from turtle import *\n\nx = 1\nx = 100\nforward(x)\nx = 200\nforward(x)")
    val java = state.toJavaState
    assert(java.toString.contains("x = 200;"), java.toString)
    assert(!java.toString.contains("double x = 200"), java.toString)
    assertEquals(distances(java), List(100.0, 200.0))
    assertEquals(distances(state.toSnapStructured), List(100.0, 200.0))
  }

  test("a plain Python main wrapper survives expression conversion without recursive wrapping") {
    val state = ProgramFixtures.python(python).toBeExpression.toPythonState
    assertEquals(state.toString.linesIterator.count(_.startsWith("def main(")), 1)
    assertEquals(distances(state.toJavaState), List(20.0, 20.0, 20.0, 100.0))
  }

  test("loose Java control flow becomes startup, not a static method declaration") {
    val state = ProgramFixtures.java("if (true) { Turtle.forward(12); }")
    assert(!state.toString.contains("static if"), state.toString)
    assertEquals(distances(state), List(12.0))
  }

  test("Java package declarations, imports and comments remain source preamble") {
    val source = "package school;\nimport java.util.List;\n// a draft\nclass Main {static void main(String[] args) {} }\n// end"
    val state = ProgramFixtures.java(source)
    assert(state.toString.startsWith("package school;\nimport java.util.List;"), state.toString)
    assertEquals("static void main".r.findAllIn(state.toString).size, 1)
    assert(!state.toString.contains("static import"))
    assert(state.toString.contains("// a draft"))
    assertEquals(ProgramFixtures.java(state.toString), state)
  }

  test("instance qualifier conversion preserves literal text") {
    val state = ProgramFixtures.java("class Label { String text() { return \"this.label\"; } }")
    val restored = state.toPythonState.toJavaState
    assert(state.toPythonState.toString.contains("this.label"))
    assert(restored.toString.contains("this.label"), restored.toString)
  }
}
