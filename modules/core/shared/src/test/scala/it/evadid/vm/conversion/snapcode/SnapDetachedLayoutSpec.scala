package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapCanvasScript}
import it.evadid.vm.conversion.snapcode.SnapTestReading
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.toXml
import munit.FunSuite

class SnapDetachedLayoutSpec extends FunSuite {
  private val program = ProgrammingState.fromRaw(
    "forward(1)\ndef unused_code():\n    forward(2)\ndef unused_code_2():\n    forward(3)\n", Python, KnownDependencies.libraries).toBeExpression
  private def read(xml: String) = SnapTestReading.read(xml)

  test("matching saved layouts preserve separate startup and detached script positions") {
    val layout = SnapCanvasLayout(Seq(SnapCanvasScript(20, 30, 1),
      SnapCanvasScript(200, 40, 1, false), SnapCanvasScript(400, 50, 1, false)))
    val xml = BeToSnap.project(program.expression, canvasLayout = layout).toXml
    val parsed = read(xml)
    assertEquals(parsed.canvasLayout, layout)
    assertEquals(ProgrammingState.fromRaw(xml, it.evadid.core.datastructures.language.AppLanguage.SnapLanguage, KnownDependencies.libraries)
      .toBeExpression.turtleCommandExecutionInfo.completedCommands.map(_.args.head), List(1.0))
  }

  test("inconsistent saved layouts are replaced with non-overlapping detached stacks") {
    val bad = SnapCanvasLayout(Seq(SnapCanvasScript(20, 30, 99), SnapCanvasScript(200, 40, 1, false)))
    val parsed = read(BeToSnap.project(program.expression, canvasLayout = bad).toXml)
    val scripts = parsed.canvasLayout.scripts
    assertEquals(scripts.map(_.hasReceiveGo), Seq(true, false, false))
    assertEquals(scripts.map(_.callCount), Seq(1, 1, 1))
    assert(scripts.sliding(2).forall(pair => pair.head.y < pair.last.y), scripts)
  }
}
