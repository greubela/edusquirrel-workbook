package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.conversion.structured.StructuredProgramConversions
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.code.defining.BeDefineClass
import it.evadid.vm.code.others.BeStartProgram
import munit.FunSuite
import upickle.default.*

class StructuredProgrammingStateSpec extends FunSuite {
  private def name(value: String) = BeEntityName.fromCodeString(value)
  private val python = """x = 100
    |def doSomething():
    |    forward(20)
    |    forward(20)
    |    forward(20)
    |def main():
    |    doSomething()
    |    forward(x)
    |main()
    |""".stripMargin
  private val java = """class Main {
    | static int x = 100;
    | static void doSomething() { forward(20); forward(20); forward(20); }
    | static void main(String[] unusableArgs) { doSomething(); forward(x); }
    |}
    |""".stripMargin
  private def distances(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args)

  private val languages = Seq(SnapLanguage, Python, Java)
  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState =
    state.convertToLanguage(language).finalState.getOrElse(fail(s"$state could not be converted to $language"))
  private def assertEmptyIn(state: ProgrammingState, language: ProgrammingLanguage, clue: String): Unit = language match {
    case SnapLanguage =>
      val xml = state.toSnapXml
      assertEquals("<script\\b".r.findAllIn(xml).size, 1, s"$clue: one script")
      assertEquals("""<block s="([^"]+)"""".r.findAllMatchIn(xml).map(_.group(1)).toList, List("receiveGo"), s"$clue: only the green flag")
    case Python =>
      assertEquals(state.toPythonStructured.toString, "def main():\n    pass\nmain()", clue)
    case Java =>
      val classes = state.toJavaStructured.definedClasses
      assertEquals(classes.keySet, Set(name("Main")), clue)
      assertEquals(SourceParsing.parse(classes(name("Main")), SourceLanguage.Java).structured.classes.head.members.map(_.code.replaceAll("\\s+", " ")),
        Vector("public static void main(String[] unusableArgs) { }"), clue)
    case other => fail(s"unexpected language $other")
  }

  test("an empty raw source is a green flag in Snap, a called main with pass in Python and a static main in Java, across all conversions") {
    def isEmpty(state: ProgrammingState) = state.toBeExpression.expression match {
      case BeStartProgram(Some(sequence)) => sequence.body.isEmpty
      case BeStartProgram(None) => true
      case _ => false
    }
    languages.foreach { origin =>
      val raw = ProgrammingState.fromRaw("", origin)
      assert(isEmpty(raw), s"raw empty $origin")
      // Every conversion chain of length three, starting from the empty raw source.
      for (first <- languages; second <- languages; third <- languages) {
        val chain = Seq(first, second, third).scanLeft(raw: ProgrammingState)(converted).tail
        chain.zip(Seq(first, second, third)).foreach { (state, language) =>
          val clue = s"raw $origin -> $first -> $second -> $third, at $language"
          assertEmptyIn(state, language, clue)
          assert(isEmpty(state), s"$clue: ${state.toBeExpression}")
          assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands, Nil, clue)
        }
      }
    }
    // The generated representations parse back as written.
    assertEquals(ProgrammingStatePythonStructured.fromRaw(ProgrammingStatePythonStructured.fromRaw("").toString), ProgrammingStatePythonStructured.fromRaw(""))
    assertEquals(ProgrammingStateJavaStructured.fromRaw(ProgrammingStateJavaStructured.fromRaw("").toString), ProgrammingStateJavaStructured.fromRaw(""))
    assert(isEmpty(ProgrammingState.fromRaw("def main():\n    pass\n\nmain()", Python)), "a hand-written entry point is read the same way")
  }

  test("Python's called main idiom is the program's entry function, which keeps its locals; a script is module code") {
    val idiom = ProgrammingState.fromRaw("x = 100\ndef main():\n    y = x\n    forward(y)\n\nmain()", Python)
    val entry = idiom.toBeExpression.expression match {
      case start: it.evadid.vm.code.others.BeStartProgram => it.evadid.vm.conversion.printing.EntryFunction.of(start)
      case _ => None
    }
    assertEquals(entry.map(_.body.body.size), Some(2), "main's body, with its local y, stays the entry function's")
    assertEquals(distances(idiom), distances(ProgrammingState.fromRaw("x = 100\nforward(x)", Python)))
    val helper = ProgrammingState.fromRaw("def main():\n    forward(1)\n\nmain()\nmain()", Python)
    assertNotEquals(helper.toBeExpression, ProgrammingState.fromRaw("forward(1)\nforward(1)", Python).toBeExpression,
      "a main called twice stays an ordinary function")
  }

  test("Python class structure is inferred, hoisted and rendered before the main script") {
    val state = ProgrammingStatePythonStructured.fromRaw("""x = 1
      |def build():
      |    class Nested:
      |        def hello(self):
      |            print('hello')
      |class Other:
      |    pass
      |forward(x)
      |""".stripMargin)
    assertEquals(state.definedClasses.keySet, Set(name("Nested"), name("Other")))
    assert(!state.mainScript.contains("class "))
    assert(state.mainScript.contains("pass"), state.mainScript)
    assert(state.toString.indexOf("class Other") < state.toString.indexOf("x = 1"))
    assertEquals(ProgrammingStatePythonStructured.fromRaw(state.toString), state)
  }

  test("Python preparation preserves internal whitespace and is idempotent, including unfinished blocks") {
    for newline <- Seq("\n", "\r\n") do {
      val code = Seq("import turtle", "", "", "def main():", "    turtle.forward(1)", "    if True:", "        ").mkString(newline)
      val prepared = ProgrammingStatePythonStructured.fromRaw(code)
      assertEquals(prepared.toString, code.take(code.lastIndexOf(newline + "    if True:")) +
        newline + "    if True:" + newline + "        pass")
      assertEquals(ProgrammingStatePythonStructured.fromRaw(prepared.toString), prepared)
      val complete = Seq("import turtle", "", "", "def main():", "    turtle.forward(1)").mkString(newline)
      assertEquals(ProgrammingStatePythonStructured.fromRaw(complete).toString, complete)
    }
  }

  test("Java nested classes are hoisted without losing opaque or unfinished bodies") {
    val state = ProgrammingStateJavaStructured.fromRaw("class Outer { void f() { class Inner { Object data; } } }")
    assertEquals(state.definedClasses.keySet, Set(name("Outer"), name("Inner")))
    assert(!state.definedClasses(name("Outer")).contains("class Inner"))
    val draft = "class Main { static void main(String[] args) { forward(\n\t "
    assertEquals(ProgrammingStateJavaStructured.fromRaw(draft).toString, draft)
  }

  test("duplicate classes retain only the first declaration and produce a warning") {
    val warnings = scala.collection.mutable.ListBuffer.empty[String]
    val result = StructuredProgramConversions.pythonParts("class A:\n    x = 1\nclass A:\n    x = 2", warnings += _)
    assert(result.definedClasses(name("A")).contains("x = 1"))
    assert(!result.remaining.contains("x = 2"))
    assertEquals(warnings.size, 1)
    val javaResult = StructuredProgramConversions.javaParts("class A { int x = 1; } class A { int x = 2; }", warnings += _)
    assert(javaResult.definedClasses(name("A")).contains("x = 1"))
    assertEquals(warnings.size, 2)
  }

  test("class words inside strings, multiline strings and comments are not definitions") {
    val py = ProgrammingStatePythonStructured.fromRaw("text = '''\nclass Fake:\n    pass\n'''\n# class Nope:\nclass Real:\n    pass")
    assertEquals(py.definedClasses.keySet, Set(name("Real")))
    val j = ProgrammingStateJavaStructured.fromRaw("class Real { String text = \"class Fake {}\"; /* class Nope {} */ }")
    assertEquals(j.definedClasses.keySet, Set(name("Real")))
  }

  test("structured states read unfinished code through the pipeline's first step") {
    // Unclosed strings, comments and blocks run to the end instead of failing.
    assertEquals(ProgrammingStateJavaStructured.fromRaw("class Open { void draw() { forward(\"x").definedClasses.keySet, Set(name("Open")))
    assertEquals(ProgrammingStatePythonStructured.fromRaw("def f(a,\n      b):\n    return (a +\n  b)\nx = 1").mainScript.linesIterator.next(), "def f(a,")
  }

  test("loose Java code is a snippet of main: methods become static Main members, declarations locals of main") {
    val state = ProgrammingStateJavaStructured.fromRaw("int y = 100; static int x = 100; void draw() { forward(x); } draw(); forward(y);")
    assertEquals(state.definedClasses.keySet, Set(name("Main")))
    assert(state.toString.contains("static int x;") && state.toString.contains("x = 100;"), "a static declaration stays a static field")
    assert(state.toString.contains("int y = 100;") && !state.toString.contains("static int y"), state.toString)
    assert(state.toString.contains("static void draw()"))
    assert(state.toString.contains("static void main(String[] unusableArgs)"))
    assertEquals(distances(state), List(100.0, 100.0))
  }

  test("the requested Python example becomes a complete Java class with static globals and helpers") {
    val result = ProgrammingStatePythonStructured.fromRaw(python).toJavaStructured
    // The turtle library is a dependency of the program, not one of its classes.
    assertEquals(result.definedClasses.keySet, Set(name("Main")))
    assert(result.availableDependencies.contains(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle))
    assertEquals(distances(result), distances(ProgrammingStatePythonStructured.fromRaw(python)))
    assert(result.toString.contains("static double x = 100;"), "a Python global is a static field: " + result.toString)
    assert(result.toString.contains("static void main(String[] unusableArgs)"), result.toString)
    assertEquals(distances(result), List(20.0, 20.0, 20.0, 100.0))
  }

  test("raw Java's static Main stays a Python class; as module code it becomes Python module code") {
    val raw = ProgrammingStateJavaStructured.fromRaw(java)
    assert(!raw.metaInformation.mainIsModule)
    val asClass = raw.toPythonStructured
    assertEquals(asClass.definedClasses.keySet, Set(name("Main")))
    assert(asClass.mainScript.trim.endsWith("\nMain.main()") && !asClass.toString.contains("\ndef main"), asClass.toString)
    assertEquals(distances(asClass), List(20.0, 20.0, 20.0, 100.0))
    assertEquals(asClass.toJavaStructured.metaInformation.mainIsModule, false)
    val result = raw.withMetaInformation(raw.metaInformation.copy(mainIsModule = true)).toPythonStructured
    assertEquals(result.definedClasses, Map.empty)
    assert(result.mainScript.contains("def do_something("), result.mainScript)
    assert(result.mainScript.trim.endsWith("def main():\n    do_something()\n    turtle.forward(x)\nmain()"), result.mainScript)
    assertEquals(distances(result), List(20.0, 20.0, 20.0, 100.0))
    assertEquals(distances(result.toJavaStructured.toPythonStructured), distances(result))
  }

  test("a class with static and instance members keeps both: static fields are the class's own variables") {
    val source = ProgrammingStateJavaStructured.fromRaw("class Shape { int distance = 10; static int angle = 90; Shape() { forward(5); } void draw() { forward(20); } }")
    val python = source.toPythonStructured.toString
    assert(python.contains("class Shape:") && python.contains("    angle: ClassVar[int] = 90") && python.contains("    distance: int = 10"), python)
    val shape = source.toBeExpression.expression.subtree.collectFirst { case owner: it.evadid.vm.code.defining.BeDefineClass => owner }.get
    assertEquals(shape.staticAttributes.map(_.name.universalInterpretation()), List("angle"))
    assertEquals(shape.attributes.map(_.name.universalInterpretation()), List("distance"))
  }

  test("ordinary Python classes are retained in Java and precede startup in BeExpression") {
    val state = ProgrammingStatePythonStructured.fromRaw("class Shape:\n    def draw(self, n: float):\n        forward(n)\n\nx = 100\nforward(x)")
    val java = state.toJavaStructured
    assert(java.definedClasses.contains(name("Shape")))
    assert(java.toString.contains("class Main"))
    val expression = state.toBeExpression.expression.asInstanceOf[BeStartProgram]
    assert(expression.startSequence.get.body.head.isInstanceOf[BeDefineClass])
    assertEquals(distances(state), List(100.0))
  }

  test("Snap export rejects unsupported classes rather than dropping them") {
    val state = ProgrammingStatePythonStructured.fromRaw("class Shape:\n    pass\n\nforward(10)")
    val before = state.toString
    intercept[IllegalArgumentException](state.toSnapXml)
    assertEquals(state.toString, before)
  }

  test("Snap project variables, custom blocks and flag startup survive structured round trips") {
    val snap = ProgrammingStatePythonStructured.fromRaw(python).toSnapScalaModel
    val restored = snap.toPythonStructured
    assert(restored.mainScript.contains("100"), restored.toString)
    assert(restored.mainScript.contains("def main("))
    assertEquals(distances(restored), List(20.0, 20.0, 20.0, 100.0))
    assertEquals(distances(restored.toJavaStructured.toPythonStructured.toSnapScalaModel.toPythonStructured), distances(restored))
    val repeated = (1 to 3).foldLeft(snap)((state, _) => state.toPythonStructured.toJavaStructured.toPythonStructured.toSnapScalaModel)
    def setVariableBlocks(xml: String) = SourceParsing.parse(xml, SourceLanguage.Snap).syntax.toOption.get
      .root.descendants.count(_.element.attribute("s").contains("doSetVar"))
    assertEquals(setVariableBlocks(repeated.toSnapXml), setVariableBlocks(snap.toSnapXml))
    assertEquals(distances(repeated), distances(restored))
  }

  test("both structured states have current JSON and MessagePack programming-state codecs") {
    val values: List[ProgrammingState] = List(ProgrammingStateJavaStructured.fromRaw(java), ProgrammingStatePythonStructured.fromRaw(python))
    values.foreach { value =>
      assertEquals(read[ProgrammingState](write(value)), value)
      assertEquals(readBinary[ProgrammingState](writeBinary(value)), value)
      assertEquals(read[ProgrammingState](write(value)).fingerprint(), value.fingerprint())
    }
    assertEquals(values.head.convertToLanguage(Python).finalState.get, values.head.toPythonStructured)
    assertEquals(values.last.convertToLanguage(Java).finalState.get, values.last.toJavaStructured)
  }

  test("Python classes with two typed instance methods preserve their instance scope") {
    val state = ProgrammingStatePythonStructured.fromRaw("class Shape:\n    def draw(self, distance: float):\n        forward(distance)\n    def turn(self, angle: float):\n        turn_right(angle)\n\nforward(10)")
    val java = state.toJavaStructured
    val shape = java.definedClasses(name("Shape"))
    assert(!shape.contains("static"), shape)
    assert(!shape.contains("self"), shape)
    val restored = java.toPythonStructured
    assert(restored.definedClasses(name("Shape")).contains("def draw(self, distance: float)"), restored.toString)
    assert(restored.definedClasses(name("Shape")).contains("def turn(self, angle: float)"), restored.toString)
    assertEquals(distances(restored), List(10.0))
  }

  test("module reassignment updates the static field rather than declaring a shadow variable") {
    val state = ProgrammingStatePythonStructured.fromRaw("x = 100\nforward(x)\nx = 200\nforward(x)")
    val java = state.toJavaStructured
    assert(java.toString.contains("x = 200;"), java.toString)
    assert(!java.toString.contains("double x = 200"), java.toString)
    assertEquals(distances(java), List(100.0, 200.0))
  }

  test("a plain Python main wrapper survives expression conversion without recursive wrapping") {
    val state = ProgrammingState.fromRaw(python, Python).toBeExpression.toPythonStructured
    assertEquals(state.toString.linesIterator.count(_.startsWith("def main(")), 1)
    assertEquals(distances(state.toJavaStructured), List(20.0, 20.0, 20.0, 100.0))
  }

  test("loose Java control flow becomes startup, not a static method declaration") {
    val state = ProgrammingStateJavaStructured.fromRaw("if (true) { forward(12); }")
    assert(!state.toString.contains("static if"), state.toString)
    assertEquals(distances(state), List(12.0))
  }

  test("repeated module assignments stay executable instead of overwriting saved defaults") {
    val state = ProgrammingStatePythonStructured.fromRaw("x = 1\nx = 2\nforward(x)")
    assertEquals(distances(state.toSnapScalaModel), List(2.0))
  }

  test("Java package declarations, imports and comments remain source preamble") {
    val source = "package school;\nimport java.util.List;\n// a draft\nclass Main {static void main(String[] args) {} }\n// end"
    val state = ProgrammingStateJavaStructured.fromRaw(source)
    assert(state.toString.startsWith("package school;\nimport java.util.List;"), state.toString)
    assertEquals("static void main".r.findAllIn(state.toString).size, 1)
    assert(!state.toString.contains("static import"))
    assert(state.toString.contains("// a draft"))
    assertEquals(ProgrammingStateJavaStructured.fromRaw(state.toString), state)
  }

  test("instance qualifier conversion preserves literal text") {
    val state = ProgrammingStateJavaStructured.fromRaw("class Label { String text() { return \"this.label\"; } }")
    val restored = state.toPythonStructured.toJavaStructured
    assert(state.toPythonStructured.toString.contains("this.label"))
    assert(restored.toString.contains("this.label"), restored.toString)
  }
}
