package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.state.ProgramFixtures.snapOf
import it.evadid.vm.conversion.ReadText

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.conversion.pythoncode.BeToPython
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.toXml
import it.evadid.vm.state.*
import it.evadid.vm.state.snap.*

import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.code.usage.BeFunctionCall

class SnapExpressionSupportSpec extends FunSuite {
  /** Snap XML converted from `python`; fails the test when the conversion is rejected or calls a block it does not define. */
  private def snapXml(python: String): String = {
    val result = snapOf(python)
    assert(result.isRight, clue = s"$python -> $result")
    val xml = result.toOption.get
    assertEquals(SnapCustomBlockRules.obsoleteCalls(xml), Nil, clue = xml)
    xml
  }

  private def printedPython(source: String): String =
    BeToPython.script(ReadText.pythonProgram(source, KnownDependencies.libraries).fullProgram, English)

  private def snapSelectors(source: String): List[String] =
    SnapExpressionSupport
      .topLevelStatements(ReadText.pythonProgram(source, KnownDependencies.libraries).fullProgram)
      .collect { case c: BeFunctionCall => c }
      .map(SnapExpressionSupport.snapSelectorOf)

  private def firstDefinition(xml: String): String =
    """(?s)<block-definition[^>]*>.*?</block-definition>""".r.findFirstIn(xml).getOrElse("")

  private def assertContains(text: String, fragments: String*): Unit =
    fragments.foreach(fragment => assert(text.contains(fragment), clue = text))

  /** Asserts a block with each Snap selector, written `s="selector"`. */
  private def assertBlocks(xml: String, selectors: String*): Unit =
    assertContains(xml, selectors.map(selector => s"""s="$selector"""") *)

  test("forward is an allowed Python name whose call passes validation") {
    assert(
      SnapTurtleCatalog.AllowedPythonNames.contains("forward"),
      clue = SnapTurtleCatalog.AllowedPythonNames.toList.sorted.mkString(",")
    )
    val program = ReadText.pythonProgram("forward(10)", KnownDependencies.libraries)
    val statements = SnapExpressionSupport.topLevelStatements(program.fullProgram)
    val call = statements.collectFirst { case c: BeFunctionCall => c }.get
    assertEquals(SnapExpressionSupport.pythonName(call), "forward")
    val args = call.arguments
    assert(args.forall(SnapControlFlow.isSupportedValue(_)), clue = args.map(_.getClass.getName).mkString(","))
    assertEquals(SnapExpressionSupport.validateSubset(program.fullProgram), Right(statements))
  }

  test("all Python statements go below one green-flag hat") {
    val xml = snapXml("forward(10)\nturn(90)")
    val script =
      """(?s)<script x="156" y="66">(.*?)</script>""".r
        .findFirstMatchIn(xml)
        .map(_.group(1))
        .getOrElse(fail(s"Missing generated script in $xml"))

    assert(script.startsWith("""<block s="receiveGo"></block>"""), clue = script)
    assertEquals("""s="receiveGo""".r.findAllIn(script).size, 1)
    assert(script.indexOf("""s="receiveGo"""") < script.indexOf("""s="forward""""), clue = script)
    assert(script.indexOf("""s="forward"""") < script.indexOf("""s="turn""""), clue = script)
  }

  test("green-flag hat is omitted when Snap generated from Python is converted back") {
    val snap = ProgrammingState.fromRaw("forward(10)\nturn(90)", Python, KnownDependencies.libraries).toSnapStructured
    val python = snap.toPythonCode

    assert(!python.contains("receive_go"), clue = python)
    assertContains(python, "forward(10)", "right(90)")
  }

  test("Python Snap cannot draw is rejected, naming the cause") {
    val causes = List(
      "move(10)" -> "move",
      "forward(1, 2)" -> "forward",
      "goto_x_y(1)" -> "goto",
      """color("not-a-color")""" -> "color",
      "def square(n):\n    forward(n)\ndef square(n):\n    turn(n)\nsquare(1)\n" -> "square")
    for (source, cause) <- causes do {
      val result = snapOf(source)
      assert(result.swap.exists(_.toLowerCase.contains(cause)), clue = s"$source -> $result")
    }
  }

  test("snapSelectorOf maps python snake_case and Python turtle aliases to Snap ids") {
    val source = "goto_x_y(1, 2)\nset_heading(90)\nreceive_go()"
    assertEquals(snapSelectors(source), List("gotoXY", "setHeading", "receiveGo"))
    snapXml(source)
    assertEquals(snapSelectors("right(90)\nleft(15)\ngoto(1, 2)\npenup()\npendown()\ncolor(\"red\")"),
      List("turn", "turnLeft", "gotoXY", "up", "down", "setColor"))
  }

  test("assignments and variable conditions become Snap variable blocks") {
    val source =
      """i = 1
        |while i < 3:
        |    i = i + 1
        |forward(i)
        |""".stripMargin
    val xml = snapXml(source)
    assertContains(printedPython(source), "i: int = 1", "while i < 3:", "i = i + 1", "forward(i)")
    assertBlocks(xml, "doSetVar", "doUntil")
  }

  test("augmented assignment becomes a change block") {
    val source =
      """steps = 1
        |steps += 2
        |""".stripMargin
    val xml = snapXml(source)
    assertContains(printedPython(source), "steps: int = 1", "steps = steps + 2")
    assertBlocks(xml, "doChangeVar")
  }

  test("comparison conditions print as infix python") {
    val source =
      """if 1 < 2:
        |    forward(10)
        |while 3 > 1:
        |    turn(90)
        |""".stripMargin
    snapXml(source)
    val python = printedPython(source)
    assertContains(python, "if 1 < 2:", "while 3 > 1:")
    assert(!python.contains("<("), clue = python)
  }

  test("empty Python becomes an empty Snap project") {
    assertEquals(ProgrammingState.fromRaw("", Python).toSnapXml, BeToSnap.empty.toXml)
  }

  test("a Snap program from Python survives serialization") {
    val a = ProgrammingState.fromRaw(snapOf("forward(12345)").toOption.get, AppLanguage.SnapLanguage, KnownDependencies.libraries)
    val stored = ProgrammingState.serializer.serialize(a)
    val restored = ProgrammingState.serializer.deserialize(stored)
    assert(stored.contains("12345"), clue = stored)
    assertEquals(restored, a)
    assert(restored.toSnapXml.contains("""s="forward""""), clue = restored.toSnapXml)
  }

  test("a program using the whole Python-compatible palette becomes Snap and prints back") {
    val source =
      """receive_go()
        |do_wait(1)
        |down()
        |steps = 10
        |doubled = steps * 2
        |for _ in range(4):
        |    forward(50)
        |    turn(90)
        |if steps < 20:
        |    goto_x_y(10, 20)
        |else:
        |    set_heading(90)
        |while not False:
        |    up()
        |clear()
        |""".stripMargin
    val xml = snapXml(source)
    val python = printedPython(source)
    assertContains(python, "receive_go()", "do_wait(1)")
    assert(python.contains("turtle.pendown()") && python.contains("turtle.penup()"), clue = python)
    assert(!python.contains("pen_up") && !python.contains("pen_down"), clue = "Python's turtle module spells pen commands penup/pendown")
    assertContains(python, "steps: int = 10", "for _ in range(4):", "forward(50)", "right(90)", "if steps < 20:",
      "goto(10, 20)", "setheading(90)", "while not False:", "up()", "clear()")
    assertBlocks(xml, "receiveGo", "forward", "turn", "gotoXY", "setHeading", "reportVariadicProduct",
      "doWait", "doRepeat", "doIfElse", "doUntil")
    // The turtle's heading 90 (up) is Snap's direction 0.
    assert(xml.contains("""<block s="setHeading"><l>0</l></block>"""), clue = xml)
  }

  test("unsupportedSnapSelectors names the wait block and the undefined custom block") {
    val xml =
      """<project><scripts><script><block s="forward"><l>10</l></block><block s="wait"><l>1</l></block><custom-block s="foo"></custom-block></script></scripts></project>"""
    val reported = SnapExpressionSupport.unsupportedSnapSelectors(xml)
    assert(reported.contains("wait"), clue = reported)
    assert(reported.exists(_.contains("'foo'")), clue = reported)
    assert(!SnapExpressionSupport.isPythonCompatibleXml(xml))
    assert(SnapExpressionSupport.isPythonCompatibleXml("""<project><scripts><script><block s="forward"><l>1</l></block></script></scripts></project>"""))
    // A block outside any script is not part of the program, so it is reported instead of dropped.
    assertEquals(SnapExpressionSupport.unsupportedSnapSelectors("""<project><block s="forward"><l>1</l></block></project>"""),
      List("'forward' outside a script"))
  }

  test("unsupportedSnapSelectors allows a custom-block whose definition declares the same blockSpec") {
    val xml =
      """<project><blocks><block-definition s="square %n" type="command"><inputs><input type="%n"></input></inputs></block-definition></blocks><scripts><script><custom-block s="square %n"><l>50</l></custom-block></script></scripts></project>"""
    assertEquals(SnapExpressionSupport.unsupportedSnapSelectors(xml), Nil)
  }

  test("unsupportedSnapSelectors reports hat and script-slot custom blocks by spec, not reporters") {
    val hat =
      """<project><blocks><block-definition s="when ready" type="hat"><inputs></inputs></block-definition></blocks></project>"""
    assert(SnapExpressionSupport.unsupportedSnapSelectors(hat).exists(_.contains("when ready")))
    val reporter =
      """<project><blocks><block-definition s="area %size" type="reporter"><inputs><input type="%n"></input></inputs></block-definition></blocks></project>"""
    assertEquals(SnapExpressionSupport.unsupportedSnapSelectors(reporter), Nil)
    val scripted =
      """<project><blocks><block-definition s="twice %action" type="command"><inputs><input type="%cs"></input></inputs></block-definition></blocks></project>"""
    assert(SnapExpressionSupport.unsupportedSnapSelectors(scripted).exists(_.contains("%cs")))
  }

  test("a counted loop with an unused variable survives blocks and back") {
    val source =
      """def circ(n):
        |    edges = 4
        |    for _ in range(edges):
        |        forward(n / edges)
        |        turn_right(360 / edges)
        |""".stripMargin
    val xml = snapXml(source)
    // An unused counter is a repeat; its count may be computed, here a variable.
    assert(xml.contains("""<block s="doRepeat"><block var="edges"/>"""), clue = xml)
    val python = printedPython(source)
    assert(python.contains("for _ in range(edges):"), clue = python)
    assert(!python.contains("for 0 in range"), clue = python)
  }

  test("a named range loop, arithmetic arguments and turtle settings become Snap blocks") {
    val source =
      """receive_go()
        |pensize(2)
        |for i in range(1, 4 + 1):
        |    forward(i * 10)
        |    turn_left(90)
        |color("red")
        |home()
        |""".stripMargin
    val xml = snapXml(source)
    assertBlocks(xml, "doFor", "reportVariadicProduct", "turnLeft", "setSize", "setColor", "home")
    assertContains(printedPython(source), "for i in range(1, 5):", "forward(i * 10)")
  }

  test("a def becomes a custom block definition with one script") {
    val source =
      """def square(n):
        |    forward(n)
        |    turn(90)
        |square(50)
        |""".stripMargin
    val xml = snapXml(source)
    assertContains(xml, """<block-definition s="square %n"""", """category="Variables"""")
    val definition = firstDefinition(xml)
    assert(definition.contains("</inputs><script>"), clue = definition)
    assert(!definition.contains("<scripts>"), clue = definition)
    assertContains(xml, """<custom-block s="square %n">""", """s="forward"""", """<palette><category name="Variables"""")
  }

  test("a custom block names its slots in the definition and types them on calls") {
    val xml = snapXml(
      """def square(size):
        |    forward(size)
        |square(50)
        |""".stripMargin
    )
    assertContains(xml, """<block-definition s="square %size"""", """<custom-block s="square %n">""")
    assertEquals(SnapCustomBlockRules.globalDefinitions(xml).map(_.blockSpec), List("square %n"))
    assertEquals(SnapCustomBlockRules.obsoleteCalls(xml), Nil)
    assert(SnapExpressionSupport.isPythonCompatibleXml(xml), clue = xml)
  }

  test("a def with only pass becomes an empty custom block") {
    val xml = snapXml(
      """def square(n):
        |    pass
        |""".stripMargin
    )
    assertContains(xml, """<block-definition s="square %n"""", """category="Variables"""")
    val definition = firstDefinition(xml)
    assert(!definition.contains("<script>"), clue = definition)
    assertContains(printedPython("def square(n):\n    pass\n"), "def square(n: Any):", "pass")
  }

  test("a custom block call drops arguments its def does not take") {
    val source =
      """def square(n):
        |    forward(n)
        |square(1, 2)
        |""".stripMargin
    val xml = snapXml(source)
    assert(xml.contains("""<custom-block s="square %n"><l>1</l></custom-block>"""), clue = xml)
    assert(!xml.contains("<l>2</l>"), clue = xml)
  }

  test("pen, position and colour names become their Snap blocks, colours as Snap colours") {
    val xml = snapXml(
      """set_x(10)
        |set_y(20)
        |pensize(3)
        |color("red")
        |""".stripMargin
    )
    assertBlocks(xml, "setXPosition", "setYPosition", "setSize", "setColor")
    assert(xml.contains("<color>255,0,0,1</color>"), clue = xml)
    assert(snapXml("""pencolor("rgb(0, 128, 0)")""").contains("<color>0,128,0,1</color>"))
  }

  test("a nested def is hoisted so its calls still resolve") {
    val xml = snapXml("for _ in range(2):\n    def square(n):\n        forward(n)\n    square(10)\n")
    assert(xml.contains("""<block-definition s="square %n""""), clue = xml)
  }

  test("a new assignment becomes a scene global, a function parameter does not") {
    val xml = snapXml("test = 0\n")
    assert(xml.contains("""s="doSetVar""""), clue = xml)
    assert(xml.contains("""<l>test</l>"""), clue = xml)
    val sceneGlobals = """</stage><variables>(.*?)</variables>""".r.findFirstMatchIn(xml).map(_.group(1)).getOrElse("")
    assert(sceneGlobals.contains("""<variable name="test"><l>0</l></variable>"""), clue = xml)
    val withGlobal = snapXml("steps = 5\n\ndef square(size):\n    forward(size)\n\nsquare(steps)\n")
    assert(withGlobal.contains("""<variable name="steps">"""), clue = withGlobal)
    assert(!withGlobal.contains("""<variable name="size">"""), clue = withGlobal)
  }

}
