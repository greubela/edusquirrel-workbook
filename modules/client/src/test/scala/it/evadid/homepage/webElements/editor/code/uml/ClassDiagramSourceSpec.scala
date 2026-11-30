package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram, UmlClassOrigin}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.abstractions.annotation.{AnnotationState, AnnotationStatus}
import munit.FunSuite

import java.time.Instant

class ClassDiagramSourceSpec extends FunSuite {
  private def diagram(name: String) =
    UmlClassDiagram(Seq(UmlClass(BeEntityName.fromCodeString(name), name, "", false, Nil, Nil, UmlClassOrigin.Program)))
  private def generated(status: AnnotationStatus, value: UmlClassDiagram) = Some(AnnotationState.Generated(status, value, Instant.EPOCH))

  test("the last generated diagram stays shown, marked stale, while a newer one runs or fails") {
    val annotation = Var(Option.empty[AnnotationState[UmlClassDiagram]])
    val source = ClassDiagramSource(annotation.signal)
    val owner = ManualOwner()
    val shown = source.shown.observe(using owner)
    val stale = source.stale.observe(using owner)
    assertEquals((shown.now(), stale.now()), (None, false))
    annotation.set(generated(AnnotationStatus.Completed, diagram("Robot")))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Robot")), false))
    annotation.set(Some(AnnotationState.Running(UmlClassDiagram(Nil), Instant.EPOCH)))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Robot")), true))
    annotation.set(generated(AnnotationStatus.Failed("unreadable"), UmlClassDiagram(Nil)))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Robot")), true))
    annotation.set(generated(AnnotationStatus.Completed, diagram("Rover")))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Rover")), false))
    owner.killSubscriptions()
  }
}
