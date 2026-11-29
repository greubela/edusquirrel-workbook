package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchToBeExpressionParser
import munit.FunSuite

class SnapDetachedRoundTripSpec extends FunSuite {
  private val source = """<project><scenes><scene><blocks/><variables/><stage><sprites><sprite><scripts>
    |<script x="50" y="60"><block s="receiveGo"/><block s="forward"><l>10</l></block></script>
    |<script x="50" y="240"><block s="forward"><l>99</l></block></script>
    |</scripts></sprite></sprites></stage></scene></scenes></project>""".stripMargin

  test("detached scripts remain unexecuted through Python and Java") {
    val original = ProgrammingState.fromRaw(source, SnapLanguage).toBeExpression
    assertEquals(original.turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(10.0))
    for converted <- Seq(original.toPythonStructured.toBeExpression, original.toJavaStructured.toBeExpression) do {
      val snap = converted.toSnapScalaModel
      assert(!snap.toSnapXml.contains("block-definition s=\"unused"), snap.toSnapXml)
      val layout = TurtleStitchToBeExpressionParser.parseProjectWithLayout(SourceParsing.parse(snap.toSnapXml, SourceLanguage.Snap).project.toTry.get).canvasLayout
      assertEquals(layout.scripts.count(_.hasReceiveGo), 1)
      assertEquals(layout.scripts.count(!_.hasReceiveGo), 1)
      assertEquals(snap.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(10.0))
      assertEquals(snap.toPythonStructured.toBeExpression.toPythonCode, original.toPythonCode)
    }
  }

  test("each detached script becomes its own numbered function and stays a separate script") {
    val separate = ProgrammingState.fromRaw(source.replace("</scripts>",
      """<script x="300" y="40"><block s="turn"><l>15</l></block></script>
        |<script x="300" y="200"><block s="forward"><l>7</l></block><block s="turn"><l>90</l></block></script>
        |</scripts>""".stripMargin), SnapLanguage).toBeExpression
    val python = separate.toPythonCode
    assert(Seq("def unused_code():", "def unused_code_2():", "def unused_code_3():").forall(python.contains), python)
    val java = separate.toJavaCode
    assert(Seq("unusedCode()", "unusedCode2()", "unusedCode3()").forall(java.contains), java)
    for converted <- Seq(separate.toPythonStructured.toBeExpression, separate.toJavaStructured.toBeExpression) do {
      val snap = converted.toSnapScalaModel
      val layout = TurtleStitchToBeExpressionParser.parseProjectWithLayout(SourceParsing.parse(snap.toSnapXml, SourceLanguage.Snap).project.toTry.get).canvasLayout
      assertEquals(layout.scripts.filterNot(_.hasReceiveGo).map(_.callCount), List(1, 1, 2), snap.toSnapXml)
      assertEquals(layout.scripts.map(_.y).distinct.size, layout.scripts.size, "stacked scripts do not share a position")
      assertEquals(snap.toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(10.0))
      assertEquals(snap.toPythonCode, python)
    }
  }

  test("a project containing only loose blocks does not gain startup commands") {
    val loose = ProgrammingState.fromRaw(source.replace("<block s=\"receiveGo\"/>", ""), SnapLanguage).toBeExpression.toSnapScalaModel
    val layout = TurtleStitchToBeExpressionParser.parseProjectWithLayout(SourceParsing.parse(loose.toSnapXml, SourceLanguage.Snap).project.toTry.get).canvasLayout
    assert(layout.scripts.forall(!_.hasReceiveGo), loose.toSnapXml)
    assertEquals(loose.toBeExpression.turtleCommandExecutionInfo.completedCommands, Nil)
  }

  test("custom calls nested in branches and their reporter arguments are not replayed as startup") {
    val python = ProgrammingStatePythonStructured.fromRaw(
      "def step(distance):\n    forward(distance)\nfor i in range(2):\n    if i == 0:\n        step(-10)\n    else:\n        step(20)\n")
    val snap = python.toSnapScalaModel
    val expected = python.toBeExpression.turtleCommandExecutionInfo.completedCommands
    assertEquals(snap.toBeExpression.turtleCommandExecutionInfo.completedCommands, expected)
    assertEquals(expected.map(_.args.head), List(-10.0, 20.0))
  }

  test("the reserved detached-code function cannot become a callable Snap block") {
    for name <- Seq("unused_code", "unused_code_2") do
      intercept[Exception](ProgrammingState.fromRaw(s"def $name():\n    forward(3)\n$name()\n", Python).toSnapXml)
  }
}
