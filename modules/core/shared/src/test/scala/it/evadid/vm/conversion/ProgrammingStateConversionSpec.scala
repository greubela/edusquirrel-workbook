package it.evadid.vm.conversion

import it.evadid.vm.compilation.java.turtle.JavaTurtleCompiler
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*

import it.evadid.vm.compilation.java.turtle.{JavaTurtleSymbolResolver as R, JavaTurtleSourceParser}
import it.evadid.vm.simulation.java.JavaTurtleInterpreter as T
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import munit.FunSuite

class ProgrammingStateConversionSpec extends FunSuite {
  /** Python to Snap XML through the one route: its structured state, BeExpression, then Snap. */
  private def snapOf(python: String): Either[String, String] =
    scala.util.Try(ProgrammingState.fromRaw(python, Python).toSnapXml).toEither.left.map(_.toString)
  private val python = "forward(10)\nturn_right(90)\nforward(5)\n"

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

  private def squareCommands(side: Int): Vector[T.Command] =
    Vector.fill(4)(Vector(T.Command(R.TurtleCommand.Forward, side), T.Command(R.TurtleCommand.TurnRight, 90))).flatten

  private val roundTripScenarios = List(
    ("recursive branching",
      """def branch(length, depth):
        |    if depth == 0:
        |        forward(length)
        |    else:
        |        branch(length / 2, depth - 1)
        |        turn_left(45)
        |        branch(length / 2, depth - 1)
        |
        |branch(64, 3)
        |""".stripMargin, true),
    ("sum of primes",
      """def sum_primes_below(limit):
        |    total = 0
        |    candidate = 2
        |    while candidate < limit:
        |        divisor = 2
        |        is_prime = True
        |        while divisor * divisor <= candidate:
        |            if candidate % divisor == 0:
        |                is_prime = False
        |            divisor = divisor + 1
        |        if is_prime:
        |            total = total + candidate
        |        candidate = candidate + 1
        |    print(total)
        |
        |sum_primes_below(30)
        |""".stripMargin, true)
  )

  private def normalized(state: ProgrammingState): String = state.toPythonCode.trim

  private def commands(state: ProgrammingState) = state.toBeExpression.turtleCommandExecutionInfo.completedCommands

  private def reserialized(state: ProgrammingState): ProgrammingState =
    ProgrammingState.serializer.deserialize(ProgrammingState.serializer.serialize(state))

  private def compiled(state: ProgrammingState) =
    it.evadid.vm.compilation.java.turtle.JavaTurtleCompiler.compile(state.toJavaCode).fold(diagnostic => fail(diagnostic.toString), identity)

  /** Snap saves project variables as well as scripts, so compare execution across that boundary. */
  private def assertAllRoundTrips(source: String, includeJava: Boolean = true)(assertSnap: String => Unit = _ => ()): Unit = {
    val expression = ProgrammingState.fromRaw(source, Python).toBeExpression
    val expected = normalized(expression)
    val snap = expression.toSnapScalaModel

    assertSnap(snap.toSnapXml)

    val baseConversions = List[(String, ProgrammingState)](
      "BeExpression -> Python -> BeExpression" -> expression.toPythonStructured.toBeExpression,
      "BeExpression -> Snap -> BeExpression" -> snap.toBeExpression,
      "Python -> Snap -> Python" -> ProgrammingState.fromRaw(source, Python).toSnapScalaModel.toPythonStructured,
      "Snap -> Python -> Snap" -> snap.toPythonStructured.toSnapScalaModel
    )
    val javaConversions = if includeJava then {
      val java = expression.toJavaStructured
      List[(String, ProgrammingState)](
        "BeExpression -> Java -> BeExpression" -> java.toBeExpression,
        "Python -> Java -> Python" -> ProgrammingState.fromRaw(source, Python).toJavaStructured.toPythonStructured
      )
    } else Nil

    (baseConversions ++ javaConversions).foreach { (route, result) =>
      if route.contains("Snap") then
        assertEquals(commands(result),
          expression.turtleCommandExecutionInfo.completedCommands, clue = route)
      else assertEquals(normalized(result), expected, clue = route)
    }

    val serializableStates = List[ProgrammingState](expression, expression.toPythonStructured, snap) ++
      (if includeJava then List(expression.toJavaStructured) else Nil)
    serializableStates.foreach { state =>
      val restored = reserialized(state)
      assertEquals(normalized(restored), normalized(state), clue = s"serialized ${state.getClass.getSimpleName}")
    }
  }

  test("one immutable state shares conversion and turtle derivations across consumers") {
    val source = ProgrammingState.fromRaw("forward(7)", Python)
    assert(source.toBeExpression eq source.toBeExpression)
    assert(source.toJavaStructured eq source.toJavaStructured)
    assert(source.toSnapXml eq source.toSnapXml)
    assert(source.toBeExpression.turtleCommandExecutionInfo eq source.toBeExpression.turtleCommandExecutionInfo)
    assert(source.toBeExpression.turtleCommandSites eq source.toBeExpression.turtleCommandSites)
    val other = ProgrammingState.fromRaw("forward(7)", Python)
    assert(!(source.derivations eq other.derivations))
    assertEquals(other.toBeExpression.turtleCommandExecutionInfo, source.toBeExpression.turtleCommandExecutionInfo)
  }

  test("unsupported program arguments cannot disappear during conversion") {
    val state = ProgrammingState.fromRaw("class Drawing { public static void main(String[] args) { print(args); } }", Java)
    val before = state.toJavaCode
    intercept[IllegalArgumentException](state.toPythonStructured)
    intercept[IllegalArgumentException](state.toSnapXml)
    assertEquals(state.toJavaCode, before)
  }

  test("grouped arithmetic and boolean conditions keep their behavior through all target states") {
    val original = ProgrammingState.fromRaw("distance = (2 + 3) * 4\nif distance == 20 and not False:\n    forward(distance)\n", Python)
    val expected = commands(original)
    assertEquals(expected.flatMap(_.args), List(20.0))
    val restored = Seq(original.toJavaStructured, original.toSnapScalaModel, original.toJavaStructured.toSnapScalaModel.toPythonStructured,
      original.toSnapScalaModel.toJavaStructured.toPythonStructured)
    restored.foreach(state => assertEquals(commands(state), expected))
  }

  test("user helpers and native turtle aliases retain distinct identities across languages") {
    val original = ProgrammingState.fromRaw("def right(distance):\n    forward(distance)\nright(7)\nrt(90)\n", Python)
    val expected = commands(original)
    assertEquals(expected.map(_.name.universalInterpretation()), List("forward", "right"))
    Seq(original.toJavaStructured, original.toSnapScalaModel, original.toSnapScalaModel.toPythonStructured).foreach { state =>
      assertEquals(commands(state), expected, clue = state.toString)
    }
  }

  test("for loop survives all ProgrammingState round trips and becomes a Snap repeat block") {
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
  }

  test("variables survive all ProgrammingState round trips") {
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
  }

  test("custom functions survive all ProgrammingState round trips as custom blocks") {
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
  }

  test("for loop, variables, and custom functions survive all ProgrammingState round trips together") {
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

  roundTripScenarios.foreach { (name, source, snapSupported) =>
    test(s"$name preserves text round trips and validates Snap conversion") {
      val original = ProgrammingState.fromRaw(source, Python).toBeExpression
      val throughPython = original.toPythonStructured.toBeExpression
      val java = original.toJavaStructured
      val throughJava = java.toBeExpression
      assertEquals(normalized(throughPython), normalized(original))
      assertEquals(normalized(throughJava), normalized(original), clue = s"Java:\n${java.toJavaCode}")
      if snapSupported then {
        val snap = original.toSnapScalaModel
        assertEquals(reserialized(snap), snap)
      } else intercept[IllegalArgumentException](original.toSnapXml)
    }
  }

  test("BeExpression and Snap round trip") {
    val expression = ProgrammingState.fromRaw(python, Python).toBeExpression
    assertEquals(normalized(expression.toSnapScalaModel.toBeExpression), normalized(expression))
  }

  test("Snap and Python round trip") {
    val snap = ProgrammingState.fromRaw(python, Python).toSnapScalaModel
    assertEquals(normalized(snap.toPythonStructured.toSnapScalaModel), normalized(snap))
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
    val original = ProgrammingState.fromRaw(source, Python)
    val snap = original.toSnapScalaModel
    assert(snap.toSnapXml.contains("reportModulus"))
    val expected = commands(original)
    assertEquals(expected.flatMap(_.args), List(10.0, 20.0, 10.0, 20.0))
    assertEquals(commands(snap), expected)
  }

  test("negative turns and pen-up return distances retain their signs in Snap") {
    val original = ProgrammingState.fromRaw("turn(-60)\npenup()\nlength = 30\nforward(-length)\npendown()\n", Python)
    assertEquals(commands(original.toSnapScalaModel), commands(original))
  }

  test("BeExpression and Java round trip") {
    val expression = ProgrammingState.fromRaw(
      "steps = 10\nif steps > 5:\n    forward(steps)\nelse:\n    backward(2)\n", Python).toBeExpression
    val java = expression.toJavaStructured
    assertEquals(java.toJavaStructured, java)
    assertEquals(normalized(java.toBeExpression), normalized(expression))
  }

  test("Java method fragments with returns reject Snap without changing their source") {
    List(
      "int value(int n) { return n; } value(2);",
      "int draw(int n) { while (n > 0) { if (n == 2) { return n; } forward(n); n = n - 1; } return 0; } draw(3);"
    ).foreach { fragment =>
      val source = "\r\n" + fragment + "\r\n\t "
      val state = ProgrammingState.fromRaw(source, Java)
      val fingerprint = state.fingerprint()
      val stored = ProgrammingState.serializer.serialize(state)
      val expression = state.toBeExpression
      assert(expression.toPythonCode.contains("return"), clue = source)
      assert(SnapExpressionSupport.validateSubset(expression.expression).isLeft, clue = source)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(state.fingerprint(), fingerprint)
      assertEquals(ProgrammingState.serializer.serialize(state), stored)
    }
  }

  test("generic Python reporter functions with untyped outputs reject Snap without mutation") {
    List(
      "def value(n):\n    return n\nvalue(2)\n"
    ).foreach { source =>
      val raw = ProgrammingState.fromRaw(source, Python)
      val rawFingerprint = raw.fingerprint()
      val state = raw.toBeExpression
      val fingerprint = state.fingerprint()
      val rendered = state.toPythonStructured
      assert(rendered.toPythonCode.contains("return"), clue = source)
      assert(SnapExpressionSupport.validateSubset(state.expression).isLeft, clue = source)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(state.toPythonStructured, rendered)
      assertEquals(state.fingerprint(), fingerprint)
      assertEquals(raw.fingerprint(), rawFingerprint)
    }
  }

  test("supported Java method fragments still convert conditionals and loops to Snap") {
    val source = "void draw(int count) { int i = 0; while (i < count) { if (i % 2 == 0) { forward(10); } else { forward(20); } i = i + 1; } } draw(3);"
    val state = ProgrammingState.fromRaw(source, Java)
    val fingerprint = state.fingerprint()
    val expression = state.toBeExpression
    assert(SnapExpressionSupport.validateSubset(expression.expression).isRight, clue = source)
    val expected = expression.turtleCommandExecutionInfo.completedCommands
    assertEquals(expected.flatMap(_.args), List(10.0, 20.0, 10.0))
    assertEquals(commands(state.toSnapScalaModel), expected)
    assertEquals(state.fingerprint(), fingerprint)
  }

  test("Java and Snap round trip") {
    val java = ProgrammingState.fromRaw("forward(10); turn_right(90); forward(5);", Java)
    val restoredJava = java.toSnapScalaModel.toJavaStructured

    assertEquals(normalized(restoredJava), normalized(java))
    assert(restoredJava.toJavaCode.contains("forward(10)"), clue = restoredJava.toJavaCode)
    assert(restoredJava.toJavaCode.contains("Turtle.turnRight(90)"), clue = restoredJava.toJavaCode)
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
    val python = ProgrammingState.fromRaw(java, Java).toPythonCode
    assert(python.contains("def draw(count: float):"), clue = python)
    assert(python.contains("while (i < count) and True:"), clue = python)
    assert(python.contains("i = i + 1"), clue = python)
    assert(python.contains("print(\"!;{}\")"), clue = python)
  }

  test("full Java classes compile through the state boundary and execute a parameterized square") {
    val state = ProgrammingState.fromRaw(squareJava(), Java)
    val program = compiled(state)
    val execution = T.execute(program)

    assertEquals(execution.status, T.Status.Completed)
    assertEquals(execution.commands, squareCommands(25))
    assertEquals(execution.commands.size, 8)
    assertEquals(program.root.entryPoint.binding.originalName, "main")
    assertEquals(program.root.methods.map(_.binding.originalName), Vector("square", "main"))
    assertEquals(JavaTurtleCompiler.compile(state.toJavaCode).map(program => T.execute(program)), Right(execution))
    assertEquals(state.toJavaStructured, state)
    assertEquals(state.toJavaCode, squareJava().trim)
  }

  test("full Java state execution distinguishes wrong square sides and turns") {
    val variants = List(
      squareJava() -> true,
      squareJava(side = 40) -> false,
      squareJava(forward = "side + 1") -> false,
      squareJava(turn = 45) -> false
    )
    variants.foreach { (source, correct) =>
      val program = compiled(ProgrammingState.fromRaw(source, Java))
      val execution = T.execute(program)
      assertEquals(execution.status, T.Status.Completed)
      assertEquals(execution.commands.size, 8)
      assertEquals(execution.commands == squareCommands(25), correct, clue = source)
    }
  }

  test("failed full Java compilation keeps the source representation and diagnostics") {
    val cases = List(
      "\tpublic class Main {\r\n\tpublic static void main(String[] args) {\r\n\t\tTurtle.forward(10);\r\n" -> JavaTurtleSourceParser.Problem.UnsupportedSyntax,
      "public class Main {\r\n\tint side = 25;\r\n\tpublic static void main(String[] args) { Turtle.forward(side); }\r\n}\r\n" -> JavaTurtleSourceParser.Problem.UnsupportedStructure,
      "public class Main {\r\n\tpublic static void main(String[] args) { float side = 25; }\r\n}\r\n" -> JavaTurtleSourceParser.Problem.UnsupportedType,
      "public class Main {\r\n\tpublic static void main(String[] args) { missing(); }\r\n}\r\n" -> JavaTurtleSourceParser.Problem.UnknownMethod
    )
    cases.foreach { (source, expectedProblem) =>
      val state = ProgrammingState.fromRaw(source, Java)
      val serialized = ProgrammingState.serializer.serialize(state)
      val fingerprint = state.fingerprint()
      it.evadid.vm.compilation.java.turtle.JavaTurtleCompiler.compile(state.toJavaCode) match {
        case Left(diagnostic) =>
          assertEquals(diagnostic.problem, expectedProblem, clue = source)
          assert(diagnostic.message.nonEmpty)
        case Right(_) => fail(s"Unsupported Java source compiled: $source")
      }
      assertEquals(JavaTurtleCompiler.compile(source).left.map(_.problem), Left(expectedProblem))
      assertEquals(ProgrammingState.serializer.serialize(state), serialized)
      assertEquals(state.fingerprint(), fingerprint)
      assertEquals(ProgrammingState.serializer.deserialize(serialized), state)
    }
  }

  test("serialized full Java classes retain CRLF tabs and runnable helper methods") {
    val source = "\r\n" + squareJava().replace("    ", "\t").replace("\n", "\r\n")
    val original = ProgrammingState.fromRaw(source, Java)
    val stored = ProgrammingState.serializer.serialize(original)
    val restored = ProgrammingState.serializer.deserialize(stored)

    assert(restored.isInstanceOf[ProgrammingStateJavaStructured])
    assertEquals(restored, original)
    assert(restored.toJavaCode.contains("\r\n\t"), restored.toJavaCode)
    assertEquals(ProgrammingState.serializer.serialize(restored), stored)
    val program = compiled(restored.toJavaStructured)
    assertEquals(T.execute(program).commands, squareCommands(25))
  }

  test("unfinished and unsupported Java cannot become an empty legacy turtle program") {
    List(
      "public class Main {",
      "class Main { public static void main(String[] args) { forward(10);",
      "this is unsupported Java"
    ).foreach { source =>
      val state = ProgrammingState.fromRaw(source, Java)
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
      val state = ProgrammingState.fromRaw(source, Java)
      assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.name.universalInterpretation()), List("forward"))
      assertEquals(state.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
      assert(state.toSnapXml.contains("forward"), clue = source)
    }
    val blockComment = ProgrammingState.fromRaw("/* class Fake {} */ forward(12);", Java)
    assertEquals(blockComment.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
  }

  test("generated Java is a complete Main class without source-name hints") {
    val state = ProgrammingState.fromRaw(
      "def draw(distance):\n    forward(distance)\ndraw(12)\n", Python).toJavaStructured
    val source = state.toJavaCode

    assert(!source.contains("EvaEntityName") && !source.contains("EvaParsingHint"), clue = source)
    assert(source.contains("class Turtle {"), clue = source)
    assert(source.contains("static void draw(double distance) {"), "the parameter's type follows its use as a distance: " + source)
    assert(source.contains("public static void main(String[] unusableArgs) {"), clue = source)
    assertEquals(commands(state).flatMap(_.args), List(12.0))
    assert(state.toSnapXml.contains("custom-block"), clue = source)
    assertEquals(state.toJavaCode, source)
  }

  test("entity hints inside literals cannot hide a Java class") {
    val source = "String a = \"//EvaEntityName(\"; class Hidden {} String b = \")\"; forward(12);"
    val state = ProgrammingState.fromRaw(source, Java)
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
      val state = ProgrammingState.fromRaw(code, Java)
      val stored = ProgrammingState.serializer.serialize(state)
      intercept[IllegalArgumentException](state.toSnapXml)
      assertEquals(ProgrammingState.serializer.serialize(state), stored)
    }
    val literal = ProgrammingState.fromRaw("String note = \"" + "(" * 2000 + "\"; forward(12);", Java)
    assertEquals(literal.toBeExpression.turtleCommandExecutionInfo.completedCommands.flatMap(_.args), List(12.0))
  }

  test("full Java state programs enforce execution limits on endless loops") {
    val source = "class Main { public static void main(String[] args) { while (true) {} } }"
    val program = compiled(ProgrammingState.fromRaw(source, Java))
    assertEquals(T.execute(program, limits = T.Limits(maxSteps = 20)), T.Execution(T.Status.LimitExceeded, Vector.empty, 20))
  }

  test("full Java state execution retains int32 overflow and negative integer division") {
    val source = "class Main { public static void main(String[] args) { " +
      "Turtle.forward(2147483647 + 1); Turtle.forward(-9 / 2); Turtle.forward(-9 % 2); } }"
    val program = compiled(ProgrammingState.fromRaw(source, Java))
    val execution = T.execute(program)
    assertEquals(execution.status, T.Status.Completed)
    assertEquals(execution.commands, Vector(Int.MinValue, -4, -1).map(value => T.Command(R.TurtleCommand.Forward, value)))
  }

  test("the full Java exercise default compiles without replacing its source or id") {
    val exercise = ProgrammingExerciseFullJava("kept-java-exercise")
    val source = exercise.defaultValue.toJavaStructured
    val stored = exercise.interactionFormat.stateSerializer.serialize(source)
    val program = compiled(source)
    val result = T.execute(program)
    assertEquals(result.status, T.Status.Completed)
    assertEquals(result.commands, Vector.empty[T.Command])
    assertEquals(exercise.elementId, "kept-java-exercise")
    assertEquals(exercise.defaultValue, source)
    assertEquals(exercise.interactionFormat.stateSerializer.serialize(source), stored)
  }

  test("compiling Java preserves a separate Snap state's ids during read-only conversions") {
    val xml = """<project><scripts><script x="70" y="80"><block s="receiveGo"/><block id="kept-forward" s="forward"><l>12</l></block></script></scripts></project>"""
    val snap = ProgrammingState.fromRaw(xml, SnapLanguage)
    val fingerprint = snap.fingerprint()
    val stored = ProgrammingState.serializer.serialize(snap)
    val program = compiled(ProgrammingState.fromRaw(squareJava(), Java))

    assertEquals(T.execute(program).commands, squareCommands(25))
    assertEquals(commands(snap).flatMap(_.args), List(12.0))
    assert(snap.toPythonCode.contains("forward(12)"), clue = snap.toPythonCode)
    assert(snap.toJavaCode.contains("forward(12)"), clue = snap.toJavaCode)
    assertEquals(snap.toSnapXml, xml)
    assertEquals(snap.fingerprint(), fingerprint)
    assertEquals(ProgrammingState.serializer.serialize(snap), stored)
    assertEquals(ProgrammingState.serializer.deserialize(stored), snap)
  }

  test("empty Snap projects convert without treating block containers as commands") {
    val states = List[ProgrammingState](
      ProgrammingStateSnapScalaModel.empty,
      ProgrammingState.fromRaw("<project><blocks/><scripts/></project>", SnapLanguage),
      ProgrammingState.fromRaw("<project><blocks></blocks><scripts><script/></scripts></project>", SnapLanguage)
    )

    states.foreach { state =>
      assertEquals(commands(state), Nil)
      assertEquals(commands(state.toPythonStructured), Nil)
      assertEquals(commands(state.toJavaStructured), Nil)
      assertEquals(state.toSnapScalaModel, state)
    }
  }

  test("unsupported Snap commands still fail conversion without changing their source") {
    val sources = List(
      """<project><scripts><script><block s="wait"><l>1</l></block></script></scripts></project>""",
      """<project><blocks><block s="wait"><l>1</l></block></blocks></project>""",
      """<project><blocks><custom-block s="unknown %n"><l>1</l></custom-block></blocks></project>"""
    )

    sources.foreach { xml =>
      val state = ProgrammingState.fromRaw(xml, SnapLanguage)
      val fingerprint = state.fingerprint()
      intercept[IllegalArgumentException](state.toPythonStructured)
      intercept[IllegalArgumentException](state.toJavaStructured)
      assertEquals(state.toSnapXml, xml)
      assertEquals(state.fingerprint(), fingerprint)
      assertEquals(reserialized(state), state)
    }
  }

  test("Java double declarations keep float hints even with integer initializers") {
    val java = ProgrammingState.fromRaw("double steps = 12; forward(steps);", Java)
    val converted = java.toPythonStructured
    // Loose Java statements run in `Main.main`, so the declaration is a typed module variable assigned there.
    assert(converted.toPythonCode.contains("steps: float\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("steps = 12"), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("Java parameter, return and local types survive conversion to Python") {
    val java = ProgrammingState.fromRaw(
      """double distance(double length, boolean enabled, String label) {
        |  double result = length;
        |  return result;
        |}
        |boolean active = true;
        |String title = "path";
        |""".stripMargin, Java)
    val converted = java.toPythonStructured
    assert(converted.toPythonCode.contains("def distance(length: float, enabled: bool, label: str) -> float:"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("result: float = length"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("active: bool\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("active = True"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("title: str\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("title = \"path\""), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("Python int hints convert with a widening warning, which hints in comments and strings do not cause") {
    val hinted = ProgrammingState.fromRaw("def side(length: int) -> int:\n    forward(length)\n    return length\n\nprint(side(10))\n", Python)
    Seq(Java, SnapLanguage).foreach { target =>
      val result = hinted.convertToLanguage(target)
      assert(result.finalState.nonEmpty, result.conversionInfo.toString)
      assert(result.conversionInfo.exists(_.warningMsg.startsWith("Python int hints were widened")), s"$target: ${result.conversionInfo}")
    }
    val plain = ProgrammingState.fromRaw("# length: int\nprint(\"x: int\")\nforward(10)\n", Python).convertToLanguage(Java)
    assert(!plain.conversionInfo.exists(_.warningMsg.startsWith("Python int hints")), plain.conversionInfo.toString)
  }

  test("uninitialized Java variables retain their annotations") {
    val converted = ProgrammingState.fromRaw("double distance;", Java).toPythonStructured
    assert(converted.toPythonCode.contains("distance: float"), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("unannotated parameters take the type their uses agree on and round trip to Snap") {
    val converted = ProgrammingState.fromRaw("def line(length):\n    forward(length)\nline(10)", Python).toBeExpression.toPythonStructured
    assert(converted.toPythonCode.contains("def line(length: float):"), clue = converted.toPythonCode)
    assert(snapOf(converted.toPythonCode).isRight, clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("parameters without evidence have usable Any hints") {
    val converted = ProgrammingState.fromRaw("def show(value):\n    print(value)\n", Python).toBeExpression.toPythonStructured
    assert(converted.toPythonCode.contains("from typing import Any\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("def show(value: Any):"), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

  test("date annotations include their import and survive Python reparsing") {
    val converted = ProgrammingState.fromRaw("Date day;", Java).toPythonStructured
    assert(converted.toPythonCode.startsWith("from datetime import date\n"), clue = converted.toPythonCode)
    assert(converted.toPythonCode.contains("day: date"), clue = converted.toPythonCode)
    assertEquals(normalized(converted.toBeExpression), converted.toPythonCode.trim)
  }

}
