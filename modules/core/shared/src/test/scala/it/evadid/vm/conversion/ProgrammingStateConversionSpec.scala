package it.evadid.vm.conversion

import it.evadid.workbook.interactions.programming.ProgrammingExercise

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand
import it.evadid.vm.simulation.turtle.{TurtleExecutionLimits, TurtleExecutionStatus}

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*

import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import munit.FunSuite

class ProgrammingStateConversionSpec extends FunSuite {
  private def reference(state: it.evadid.workbook.interactions.programming.state.ProgrammingState) =
    it.evadid.workbook.abstractions.InteractionFormat.referenceOf(it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat, state)

  /** Python to Snap XML through the one route: its structured state, BeExpression, then Snap. */
  private def snapOf(python: String): Either[String, String] =
    scala.util.Try(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries).toSnapXml).toEither.left.map(_.toString)

  private def squareJava(side: Int = 25, forward: String = "side", turn: Int = 90): String =
    s"""public class Main {
       |    static void square(int side) {
       |        for (int i = 0; i < 4; i += 1) {
       |            Turtle.forward($forward);
       |            Turtle.turnRight($turn);
       |        }
       |    }
       |    public static void main(String[] args) {
       |        square($side);
       |    }
       |}
       |""".stripMargin

  private def squareCommands(side: Int): List[TurtleCommand[Double]] =
    List.fill(4)(List(TurtleCommand.Forward(side.toDouble), TurtleCommand.Right(90.0))).flatten

  private def normalized(state: ProgrammingState): String = state.toPythonCode.trim

  private def commands(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands

  private def reserialized(state: ProgrammingState): ProgrammingState =
    ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state))

  /** The run of `state` through the one pipeline, its BeExpression. */
  private def executed(state: ProgrammingState, limits: TurtleExecutionLimits = TurtleExecutionLimits()) =
    state.toBeExpression.execute(limits = limits)
  private def drawn(state: ProgrammingState) = executed(state).moduleCommands(it.evadid.vm.modules.BeModules.Turtle)

  /** Snap saves project variables as well as scripts, so compare execution across that boundary. */
  private def assertAllRoundTrips(source: String, includeJava: Boolean = true)(assertSnap: String => Unit = _ => ()): Unit = {
    val expression = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toBeExpression
    val expected = normalized(expression)
    val snap = expression.toSnapStructured

    assertSnap(snap.toSnapXml)

    val baseConversions = List[(String, ProgrammingState)](
      "BeExpression -> Python -> BeExpression" -> expression.toPythonState.toBeExpression,
      "BeExpression -> Snap -> BeExpression" -> snap.toBeExpression,
      "Python -> Snap -> Python" -> ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toSnapStructured.toPythonState,
      "Snap -> Python -> Snap" -> snap.toPythonState.toSnapStructured
    )
    val javaConversions = if includeJava then {
      val java = expression.toJavaState
      assertEquals(java.toJavaState, java)
      List[(String, ProgrammingState)](
        "BeExpression -> Java -> BeExpression" -> java.toBeExpression,
        "Python -> Java -> Python" -> ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries).toJavaState.toPythonState
      )
    } else Nil

    (baseConversions ++ javaConversions).foreach { (route, result) =>
      if route.contains("Snap") then
        assertEquals(commands(result),
          expression.turtleCommandExecutionInfo.completedCommands, clue = route)
      else assertEquals(normalized(result), expected, clue = route)
    }

    val serializableStates = List[ProgrammingState](expression, expression.toPythonState, snap) ++
      (if includeJava then List(expression.toJavaState) else Nil)
    serializableStates.foreach { state =>
      val restored = reserialized(state)
      assertEquals(normalized(restored), normalized(state), clue = s"serialized ${state.getClass.getSimpleName}")
    }
  }

  test("equal immutable states share conversion and turtle derivations across consumers") {
    val source = ProgrammingState.fromRaw("forward(7)", Python, KnownDependencies.libraries)
    assert(source.toBeExpression eq source.toBeExpression)
    assert(source.toJavaState eq source.toJavaState)
    assert(source.toSnapXml eq source.toSnapXml)
    assert(source.toBeExpression.turtleCommandExecutionInfo eq source.toBeExpression.turtleCommandExecutionInfo)
    assert(source.toBeExpression.turtleCommandSites eq source.toBeExpression.turtleCommandSites)
    val other = ProgrammingState.fromRaw("forward(7)", Python, KnownDependencies.libraries)
    assert(other.toBeExpression eq source.toBeExpression)
    assertEquals(other.toBeExpression.turtleCommandExecutionInfo, source.toBeExpression.turtleCommandExecutionInfo)
  }

  test("a block answer keeping Java an earlier reading could not read is read again as Java and its edits") {
    import it.evadid.vm.code.abstractions.BeExpression
    import it.evadid.vm.code.errors.{BeExpressionUnsupported, BeSourcePlaceholder}
    val array = "int[] myArr = new int[3];"
    def program(body: String) = s"public class Zeichnung {\n    public static void main(String[] args) {\n$body\n    }\n}\n"
    // The answer as a block answer whose array line an earlier version kept as unsupported Java source.
    val read = ProgrammingState.fromRaw(program("Turtle.forward(60);\nTurtle.turnLeft(90);\nConfig.limit = 3;"), Java,
      Set(KnownDependencies.turtle)).toBeExpression
    val stored = ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(ProgrammingStateBeExpression(
      BeExpression.rewritten(read.expression) { case _: BeExpressionUnsupported => BeExpressionUnsupported(array, Some(Java)) },
      read.availableDependencies)))
    def placeholders(state: ProgrammingState) = state.toBeExpression.expression.subtree.collect { case value: BeSourcePlaceholder => value.originalSource }
    def status(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.executionStatus
    assertEquals(placeholders(stored).toList, List(array))
    assertNotEquals(status(stored), TurtleExecutionStatus.Completed)
    // The Java tab converts it: the placeholder is written as its text, which the current reading reads.
    val java = stored.toJavaState
    assert(java.moduleTexts.head.contains(array), java.moduleTexts.head)
    assertEquals(placeholders(java).toList, Nil)
    assertEquals(status(java), TurtleExecutionStatus.Completed)
    // An edit is text, read again.
    val moved = ProgrammingStateTextBased.fromRaw(java.moduleTexts.head.replace(array, "").replace("Turtle.forward(60);", s"Turtle.forward(60);\n        $array"),
      Java, java.availableDependencies)
    assertEquals(placeholders(moved).toList, Nil)
    assertEquals(status(moved), TurtleExecutionStatus.Completed)
  }

  test("unsupported program arguments cannot disappear during conversion") {
    val state = ProgrammingState.fromRaw("class Drawing { public static void main(String[] args) { print(args); } }", Java, KnownDependencies.libraries)
    val before = state.toJavaCode
    intercept[IllegalArgumentException](state.toPythonState)
    intercept[IllegalArgumentException](state.toSnapXml)
    assertEquals(state.toJavaCode, before)
  }

  test("grouped arithmetic and boolean conditions keep their behavior through all target states") {
    val original = ProgrammingState.fromRaw("distance = (2 + 3) * 4\nif distance == 20 and not False:\n    forward(distance)\n", Python, KnownDependencies.libraries)
    val expected = commands(original)
    assertEquals(expected.flatMap(_.args), List(20.0))
    val restored = Seq(original.toJavaState, original.toSnapStructured, original.toJavaState.toSnapStructured.toPythonState,
      original.toSnapStructured.toJavaState.toPythonState)
    restored.foreach(state => assertEquals(commands(state), expected))
  }

  test("user helpers and native turtle aliases retain distinct identities across languages") {
    val original = ProgrammingState.fromRaw("def right(distance):\n    forward(distance)\nright(7)\nrt(90)\n", Python, KnownDependencies.libraries)
    val expected = commands(original)
    assertEquals(expected.map(_.name.universalInterpretation()), List("forward", "right"))
    Seq(original.toJavaState, original.toSnapStructured, original.toSnapStructured.toPythonState).foreach { state =>
      assertEquals(commands(state), expected, clue = state.toString)
    }
  }

  test("loops, variables and custom functions survive all ProgrammingState round trips and become Snap blocks") {
    assertAllRoundTrips(
      """for _ in range(4):
        |    forward(10)
        |    turn_right(90)
        |""".stripMargin,
      includeJava = false // Java reserves `_`; the Java representation cannot spell this anonymous loop variable.
    ) { xml =>
      assert(xml.contains("""s="doRepeat"""), clue = xml)
      assert(!xml.contains("""s="doFor"""), clue = xml)
    }
    assertAllRoundTrips(
      """steps = 10
        |forward(steps)
        |steps = steps + 5
        |forward(steps)
        |""".stripMargin
    ) { xml =>
      assert(xml.contains("""<variable name="steps"><l>10</l></variable>"""), clue = xml)
      assert(xml.contains("""s="doChangeVar"""), clue = xml)
      assert(xml.contains("""var="steps"""), clue = xml)
    }
    assertAllRoundTrips(
      """def line(length):
        |    forward(length)
        |
        |line(25)
        |""".stripMargin
    ) { xml =>
      assert(xml.contains("""<block-definition s="line %length"""), clue = xml)
      assert(xml.contains("""<custom-block s="line %n"""), clue = xml)
    }
    assertAllRoundTrips(
      """def polygon(sides, length):
        |    angle = 360 / sides
        |    for _ in range(4):
        |        forward(length)
        |        turn_right(angle)
        |
        |side_count = 4
        |polygon(side_count, 30)
        |""".stripMargin,
      includeJava = false // Keep the anonymous range so Snap can use its simpler repeat block.
    ) { xml =>
      assert(xml.contains("""<block-definition s="polygon %sides %length"""), clue = xml)
      assert(xml.contains("""s="doRepeat"""), clue = xml)
      assert(xml.contains("""s="doSetVar"""), clue = xml)
      assert(xml.contains("""<custom-block s="polygon %n %n"""), clue = xml)
    }
  }

  test("modulo conditionals and loops remain executable after switching to Snap") {
    val source = """i = 0
      |while i < 4:
      |    if i % 2 == 0:
      |        forward(10)
      |    else:
      |        forward(20)
      |    i = i + 1
      |""".stripMargin
    val original = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)
    val snap = original.toSnapStructured
    assert(snap.toSnapXml.contains("reportModulus"))
    val expected = commands(original)
    assertEquals(expected.flatMap(_.args), List(10.0, 20.0, 10.0, 20.0))
    assertEquals(commands(snap), expected)
  }

  test("negative turns and pen-up return distances retain their signs in Snap") {
    val original = ProgrammingState.fromRaw("turn(-60)\npenup()\nlength = 30\nforward(-length)\npendown()\n", Python, KnownDependencies.libraries)
    assertEquals(commands(original.toSnapStructured), commands(original))
  }

  test("Java method fragments with returns reject Snap without changing their source") {
    List(
      "int value(int n) { return n; } value(2);",
      "int draw(int n) { while (n > 0) { if (n == 2) { return n; } forward(n); n = n - 1; } return 0; } draw(3);"
    ).foreach { fragment =>
      val source = "\r\n" + fragment + "\r\n\t "
      val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
      val fingerprint = reference(state)
      val stored = ProgrammingState.serializer.serialize(state)
      val expression = state.toBeExpression
      assert(expression.toPythonCode.contains("return"), clue = source)
      assert(SnapExpressionSupport.validateSubset(expression.expression).isLeft, clue = source)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(reference(state), fingerprint)
      assertEquals(ProgrammingState.serializer.serialize(state), stored)
    }
  }

  test("generic Python reporter functions with untyped outputs reject Snap without mutation") {
    List(
      "def value(n):\n    return n\nvalue(2)\n"
    ).foreach { source =>
      val raw = ProgrammingState.fromRaw(source, Python, KnownDependencies.libraries)
      val rawFingerprint = reference(raw)
      val state = raw.toBeExpression
      val fingerprint = reference(state)
      val rendered = state.toPythonState
      assert(rendered.toPythonCode.contains("return"), clue = source)
      assert(SnapExpressionSupport.validateSubset(state.expression).isLeft, clue = source)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(state.toPythonState, rendered)
      assertEquals(reference(state), fingerprint)
      assertEquals(reference(raw), rawFingerprint)
    }
  }

  test("supported Java method fragments still convert conditionals and loops to Snap") {
    val source = "void draw(int count) { int i = 0; while (i < count) { if (i % 2 == 0) { forward(10); } else { forward(20); } i = i + 1; } } draw(3);"
    val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val fingerprint = reference(state)
    val expression = state.toBeExpression
    assert(SnapExpressionSupport.validateSubset(expression.expression).isRight, clue = source)
    val expected = expression.turtleCommandExecutionInfo.completedCommands
    assertEquals(expected.flatMap(_.args), List(10.0, 20.0, 10.0))
    assertEquals(commands(state.toSnapStructured), expected)
    assertEquals(reference(state), fingerprint)
    // Loose Java may call the turtle by its Python names; Snap gives them back as the Turtle class's methods.
    val aliases = ProgrammingState.fromRaw("forward(10); turn_right(90); forward(5);", Java, KnownDependencies.libraries)
    val restored = aliases.toSnapStructured.toJavaState
    assertEquals(commands(restored), commands(aliases))
    assert(restored.toJavaCode.contains("Turtle.turnRight(90)"), clue = restored.toJavaCode)
  }

  test("Java parser handles functions, loops, booleans, and string punctuation") {
    val java =
      """void draw(int count){
        |  int i = 0;
        |  while(i < count && true){
        |    println("!;{}");
        |    i = i + 1;
        |  }
        |}
        |draw(2);
        |""".stripMargin
    val python = ProgrammingState.fromRaw(java, Java, KnownDependencies.libraries).toPythonCode
    assert(python.contains("def draw(count: int):"), clue = python)
    assertEquals(ProgrammingState.fromRaw(python, Python, KnownDependencies.libraries).toBeExpression.programExecution.stdout, "!;{}\n!;{}\n", python)
  }

  test("full Java classes run through the shared expression and draw a parameterized square") {
    val state = ProgrammingState.fromRaw(squareJava(), Java, KnownDependencies.libraries)
    val execution = executed(state)
    assertEquals(execution.status, TurtleExecutionStatus.Completed)
    assertEquals(execution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), squareCommands(25))
    // `square` is a helper; `main` is the program's entry function, which keeps its locals.
    assertEquals(state.toBeExpression.expression.subtree.collect { case function: it.evadid.vm.code.defining.BeDefineFunction =>
      function.functionTypeInfo.displayName.universalInterpretation() }.filter(Set("square", "main")).toSet, Set("square", "main"))
    assertEquals(state.toJavaCode, squareJava().trim)
  }

  test("full Java state execution distinguishes wrong square sides and turns") {
    // The correct square is drawn by the test above.
    List(squareJava(side = 40), squareJava(forward = "side + 1"), squareJava(turn = 45)).foreach { source =>
      val commands = drawn(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries))
      assertEquals(commands.size, 8)
      assertNotEquals(commands, squareCommands(25), clue = source)
    }
  }

  test("Java the shared expression cannot represent is reported, not run partially") {
    val cases = List(
      "\tpublic class Main {\r\n\tpublic static void main(String[] args) {\r\n\t\tTurtle.forward(10);\r\n",
      "public class Main {\r\n\tpublic static void main(String[] args) { missing(); }\r\n}\r\n"
    )
    cases.foreach { source =>
      val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
      val result = ProgrammingStateConverter.convertToLanguage(state, Python)
      assert(result.losesFunctionality || state.toBeExpression.unknownDependency.nonEmpty, clue = source)
      assertEquals(ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state)), state)
    }
  }

  test("serialized full Java classes retain CRLF tabs and runnable helper methods") {
    val source = "\r\n" + squareJava().replace("    ", "\t").replace("\n", "\r\n")
    val original = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    val stored = ProgrammingState.serializer.serialize(original)
    val restored = ProgrammingState.serializer.deserialize(stored)

    assert(restored.isInstanceOf[ProgrammingStateTextBased])
    assertEquals(restored, original)
    assert(restored.toJavaCode.contains("\r\n\t"), restored.toJavaCode)
    assertEquals(ProgrammingState.serializer.serialize(restored), stored)
    assertEquals(drawn(restored), squareCommands(25))
  }

  test("unfinished and unsupported Java cannot become an empty legacy turtle program") {
    List(
      "public class Main {",
      "class Main { public static void main(String[] args) { forward(10);",
      "this is unsupported Java"
    ).foreach { source =>
      val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
      val stored = ProgrammingState.serializer.serialize(state)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(ProgrammingState.serializer.serialize(state), stored)
    }
  }

  test("class words inside Java comments and strings do not classify fragments as classes") {
    val sources = List(
      "// class Fake {}\nforward(12);",
      "String note = \"class Fake { }\"; forward(12);"
    )
    sources.foreach { source =>
      val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
      assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.name.universalInterpretation()), List("forward"))
      assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
      assert(state.toSnapXml.contains("forward"), clue = source)
    }
    val blockComment = ProgrammingState.fromRaw("/* class Fake {} */ forward(12);", Java, KnownDependencies.libraries)
    assertEquals(blockComment.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
  }

  test("generated Java is a complete Main class without source-name hints") {
    val state = ProgrammingState.fromRaw(
      "def draw(distance):\n    forward(distance)\ndraw(12)\n", Python, KnownDependencies.libraries).toJavaState
    val source = state.toJavaCode

    assert(!source.contains("EvaEntityName") && !source.contains("EvaParsingHint"), clue = source)
    assert(!source.contains("class Turtle"), "the library is a dependency, not part of the program: " + source)
    assert(state.availableDependencies.contains(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle), clue = source)
    assert(source.contains("static void draw(int distance) {"), "the parameter's type follows its use as a distance: " + source)
    assert(source.contains("public static void main(String[] unusableArgs) {"), clue = source)
    assertEquals(commands(state).flatMap(_.args), List(12.0))
    assert(state.toSnapXml.contains("custom-block"), clue = source)
    assertEquals(state.toJavaCode, source)
  }

  test("entity hints inside literals cannot hide a Java class") {
    val source = "String a = \"//EvaEntityName(\"; class Hidden {} String b = \")\"; forward(12);"
    val state = ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries)
    intercept[IllegalArgumentException](state.toSnapXml)
  }

  test("Java turtle classification bounds parser input and rejects unclosed lexemes") {
    val sources = List(
      "forward(" + "(" * 2000 + "1" + ")" * 2000 + ");",
      "boolean flag = " + "!" * 2000 + "true;",
      "forward(1);" * 4000,
      "String note = \"unfinished",
      "String note = \"line\nnext\";",
      "String note = \"line\\\nnext\";",
      "String note = \"line\\\rnext\";"
    )
    sources.foreach { code =>
      val state = ProgrammingState.fromRaw(code, Java, KnownDependencies.libraries)
      val stored = ProgrammingState.serializer.serialize(state)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(ProgrammingState.serializer.serialize(state), stored)
    }
    val literal = ProgrammingState.fromRaw("String note = \"" + "(" * 2000 + "\"; forward(12);", Java, KnownDependencies.libraries)
    assertEquals(literal.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
  }

  test("full Java state programs enforce execution limits on endless loops") {
    val source = "class Main { public static void main(String[] args) { while (true) {} } }"
    val execution = executed(ProgrammingState.fromRaw(source, Java, KnownDependencies.libraries), TurtleExecutionLimits(maxSteps = 20))
    assertEquals(execution.status, TurtleExecutionStatus.LimitExceeded)
    assertEquals(execution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), Nil)
  }

  test("Java integer arithmetic runs with the shared numeric semantics") {
    // Integer division and remainder keep Java's meaning; the shared numeric type has no fixed width, so int overflow
    // is not preserved (programming-conversions.md), which no conversion reports.
    val state = ProgrammingState.fromRaw("class Main { public static void main(String[] args) { " +
      "int big = 2147483647; Turtle.forward(big + 1); Turtle.forward(9 / 2); Turtle.forward(9 % 2); } }", Java, KnownDependencies.libraries)
    assertEquals(drawn(state).map(_.args.head), List(2147483648.0, 4.0, 1.0))
    assertEquals(ProgrammingStateConverter.convertToLanguage(state, Python).messages, Vector.empty)
  }

  test("the full Java exercise default runs without replacing its source or id") {
    val exercise = ProgrammingExercise.java("kept-java-exercise")
    val source = exercise.defaultValue.toJavaState
    val stored = exercise.interactionFormat.stateSerializer.serialize(source)
    val result = executed(source)
    assertEquals(result.status, TurtleExecutionStatus.Completed)
    assertEquals(result.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), Nil)
    assertEquals(exercise.elementId, "kept-java-exercise")
    assertEquals(exercise.defaultValue, source)
    assertEquals(exercise.interactionFormat.stateSerializer.serialize(source), stored)
  }

  test("running Java preserves a separate Snap state's ids during read-only conversions") {
    val xml = """<project><scripts><script x="70" y="80"><block s="receiveGo"/><block id="kept-forward" s="forward"><l>12</l></block></script></scripts></project>"""
    val snap = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
    val fingerprint = reference(snap)
    val stored = ProgrammingState.serializer.serialize(snap)
    assertEquals(drawn(ProgrammingState.fromRaw(squareJava(), Java, KnownDependencies.libraries)), squareCommands(25))
    assertEquals(commands(snap).flatMap(_.args), List(12.0))
    assert(snap.toPythonCode.contains("forward(12)"), clue = snap.toPythonCode)
    assert(snap.toJavaCode.contains("forward(12)"), clue = snap.toJavaCode)
    assertEquals(snap.toSnapXml, xml)
    assertEquals(reference(snap), fingerprint)
    assertEquals(ProgrammingState.serializer.serialize(snap), stored)
    assertEquals(ProgrammingState.serializer.deserialize(stored), snap)
  }

  test("empty Snap projects convert without treating block containers as commands") {
    val states = List[ProgrammingState](
      ProgrammingStateSnapStructured.empty,
      ProgrammingState.fromRaw("<project><blocks/><scripts/></project>", SnapLanguage, KnownDependencies.libraries),
      ProgrammingState.fromRaw("<project><blocks></blocks><scripts><script/></scripts></project>", SnapLanguage, KnownDependencies.libraries)
    )

    states.foreach { state =>
      assertEquals(commands(state), Nil)
      assertEquals(commands(state.toPythonState), Nil)
      assertEquals(commands(state.toJavaState), Nil)
      assertEquals(state.toSnapStructured, state)
    }
  }

  test("unsupported Snap commands still fail conversion without changing their source") {
    val sources = List(
      """<project><scripts><script><block s="wait"><l>1</l></block></script></scripts></project>""",
      """<project><blocks><block s="wait"><l>1</l></block></blocks></project>""",
      """<project><blocks><custom-block s="unknown %n"><l>1</l></custom-block></blocks></project>"""
    )

    sources.foreach { xml =>
      val state = ProgrammingState.fromRaw(xml, SnapLanguage, KnownDependencies.libraries)
      val fingerprint = reference(state)
      intercept[IllegalArgumentException](state.toPythonState)
      intercept[IllegalArgumentException](state.toJavaState)
      assertEquals(state.toSnapXml, xml)
      assertEquals(reference(state), fingerprint)
      assertEquals(reserialized(state), state)
    }
  }

  test("Java parameter, return and local types survive conversion to Python") {
    val java = ProgrammingState.fromRaw(
      """double distance(double length, boolean enabled, String label) {
        |  double result = length;
        |  return result;
        |}
        |boolean active = true;
        |String title = "path";
        |""".stripMargin, Java, KnownDependencies.libraries)
    val converted = java.toPythonState
    assert(converted.toPythonCode.contains("def distance(length: float, enabled: bool, label: str) -> float:"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("result: float = length"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("    active: bool = True\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("    title: str = \"path\""), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("Python int hints convert without a warning and stay whole numbers in Java and through Snap") {
    val hinted = ProgrammingState.fromRaw("def side(length: int) -> int:\n    forward(length)\n    return length\n\nprint(side(10))\n", Python, KnownDependencies.libraries)
    Seq(Java, SnapLanguage).foreach { target =>
      val result = ProgrammingStateConverter.convertToLanguage(hinted, target)
      assert(result.toOption.nonEmpty, result.messages.toString)
      assert(!result.losesFunctionality, s"$target: ${result.messages}")
    }
    assert(hinted.toJavaState.toString.contains("static int side(int length)"), hinted.toJavaState.toString)
    val viaSnap = hinted.toSnapStructured.toPythonState.toString
    assert(viaSnap.contains("def side(length: int) -> int:"), viaSnap)
  }

  test("unannotated parameters take the type their uses agree on and round trip to Snap") {
    val converted = ProgrammingState.fromRaw("def line(length):\n    forward(length)\nline(10)", Python, KnownDependencies.libraries).toBeExpression.toPythonState
    assert(converted.toPythonCode.contains("def line(length: int):"), clue = converted.toPythonCode)
    assert(snapOf(converted.toPythonCode).isRight, clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("parameters without evidence have usable Any hints") {
    val converted = ProgrammingState.fromRaw("def show(value):\n    print(value)\n", Python, KnownDependencies.libraries).toBeExpression.toPythonState
    assert(converted.toPythonCode.contains("from typing import Any\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("def show(value: Any):"), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

}
