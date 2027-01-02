package it.evadid.vm.execution.unittest

import it.evadid.vm.execution.RunnableProgram

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.snapcode.SourceParsing
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateSnapStructured, SnapStateMetaInformation}
import it.evadid.vm.state.snap.SnapScalaModel
import munit.FunSuite

class TypedSnapExecutionSpec extends FunSuite {
  test("unit-test conversion reads semantic nodes directly, without reparsing lexical XML metadata") {
    val xml = """<project><stage><sprites><sprite><scripts><script><block s="receiveGo"/><block s="forward"><l>10</l></block></script></scripts></sprite></sprites></stage></project>"""
    val document = SourceParsing.snap(xml).syntax.toOption.get
    val expected = RunnableProgram.of(ProgrammingStateSnapStructured(document, SnapStateMetaInformation(Set.empty))).testModule(shared = false)
    val root = document.root.asInstanceOf[SnapScalaModel.Project]
    val lexicalChange = document.copy(nodes = Vector(root.copy(element = root.element.copy(closing = "</different>"))))
    val typed = ProgrammingStateSnapStructured(lexicalChange, SnapStateMetaInformation(Set.empty))
    assert(SourceParsing.snap(typed.toSnapXml).syntax.isLeft)
    assertEquals(RunnableProgram.of(typed).testModule(shared = false), expected)
    assert(expected.isRight)
  }

  test("a Snap state runs as its one reading to the shared tree, variables and custom blocks included") {
    val program = ProgrammingState.fromRaw(
      "from turtle import *\n\ndef square(n):\n    for i in range(4):\n        forward(n)\n        left(90)\n\nsize = 30\nsquare(size)\n",
      AppLanguage.Python, Set(KnownDependencies.turtle))
    val snap = program.toSnapStructured
    val run = RunnableProgram.of(snap).testModule(shared = false)
    assert(run.isRight, run.toString)
    assertEquals(run, RunnableProgram.of(snap.toBeExpression).testModule(shared = false))
  }
}
