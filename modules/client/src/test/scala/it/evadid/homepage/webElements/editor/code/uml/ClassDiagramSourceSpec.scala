package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram, UmlClassOrigin}
import it.evadid.vm.naming.BeEntityName
import munit.FunSuite

class ClassDiagramSourceSpec extends FunSuite {
  private def diagram(name: String) =
    UmlClassDiagram(Seq(UmlClass(BeEntityName.fromCodeString(name), name, "", false, Nil, Nil, UmlClassOrigin.Program)))

  test("the newest annotated diagram is shown, marked stale while a newer answer exists") {
    val latest = Var(Option.empty[(UmlClassDiagram, Boolean)])
    val source = ClassDiagramSource(latest.signal)
    val owner = ManualOwner()
    val shown = source.shown.observe(using owner)
    val stale = source.stale.observe(using owner)
    assertEquals((shown.now(), stale.now()), (None, false))
    latest.set(Some(diagram("Robot") -> false))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Robot")), false))
    latest.set(Some(diagram("Robot") -> true))
    assertEquals((shown.now(), stale.now()), (Some(diagram("Robot")), true))
    owner.killSubscriptions()
  }
}
