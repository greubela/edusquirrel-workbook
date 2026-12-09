package it.evadid.vm.conversion.unittest

import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapStructured
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import munit.FunSuite

class TypedSnapExecutionSpec extends FunSuite {
  test("unit-test conversion reads semantic nodes directly, without reparsing lexical XML metadata") {
    val xml = """<project><stage><sprites><sprite><scripts><script><block s="receiveGo"/><block s="forward"><l>10</l></block></script></scripts></sprite></sprites></stage></project>"""
    val document = SourceParsing.snap(xml).syntax.toOption.get
    val expected = ProgramForUnitTestExecution.fromState(ProgrammingStateSnapStructured(document, it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation(Set.empty)))
    val root = document.root.asInstanceOf[SnapScalaModel.Project]
    val lexicalChange = document.copy(nodes = Vector(root.copy(element = root.element.copy(closing = "</different>"))))
    val typed = ProgrammingStateSnapStructured(lexicalChange, it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation(Set.empty))
    assert(SourceParsing.snap(typed.toSnapXml).syntax.isLeft)
    assertEquals(ProgramForUnitTestExecution.fromState(typed), expected)
    assert(expected.isRight)
  }

  test("a Snap state runs as its one reading to the shared tree, variables and custom blocks included") {
    val program = it.evadid.workbook.interactions.programming.state.ProgrammingState.fromRaw(
      "def square(n):\n    for i in range(4):\n        forward(n)\n        left(90)\n\nsize = 30\nsquare(size)\n",
      it.evadid.core.datastructures.language.AppLanguage.Python, Set(it.evadid.vm.conversion.dependencies.KnownDependencies.turtle))
    val snap = program.toSnapStructured
    val run = ProgramForUnitTestExecution.fromState(snap)
    assert(run.isRight, run.toString)
    assertEquals(run, ProgramForUnitTestExecution.fromState(snap.toBeExpression))
  }
}
