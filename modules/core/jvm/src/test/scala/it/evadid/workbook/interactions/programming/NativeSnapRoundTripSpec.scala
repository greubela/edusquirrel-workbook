package it.evadid.workbook.interactions.programming

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.tree.BeFreeScripts
import it.evadid.vm.modules.BeModules
import it.evadid.vm.simulation.ProgramEntry
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel.Script
import munit.FunSuite

/** A project built in the native Snap editor (`say-join-free-scripts.xml`): loops, a coordinate jump, `say`,
  * `say … for … secs` and `join` in a green-flag script, plus free scripts that never run. Through Python or
  * Java and back it keeps its program: what each script prints and draws, and the free scripts as the uncalled
  * functions `unused_code` and `unused_code_2`, which are separate free scripts in Snap again.
  */
class NativeSnapRoundTripSpec extends FunSuite {
  private val native = ProgrammingStateSnapStructured.fromRaw(NativeSnapFixtures.read("say-join-free-scripts.xml"), KnownDependencies.libraries)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }
  private def text(state: ProgrammingState, language: ProgrammingLanguage): String = language match {
    case Python => state.toPythonState.toString
    case Java => state.toJavaState.toString
    case _ => state.toSnapXml
  }
  private def freeScripts(state: ProgrammingState): Seq[String] =
    BeFreeScripts.of(BeProgram(state.toBeExpression.expression)).map(_._2.functionTypeInfo.displayName.universalInterpretation())
  /** What the startup run and a call of each free script, by its name in the state's language, print and draw. */
  private def behaviour(state: ProgrammingState): Seq[(String, List[Any], String)] = {
    val scripts = if state.associatedLanguage == Java then Seq("unusedCode", "unusedCode2") else freeScripts(native)
    (ProgramEntry.Startup +: scripts.map(ProgramEntry.Call(_))).map { entry =>
      val run = state.toBeExpression.execute(entry)
      (run.stdout, run.moduleCommands(BeModules.Turtle), run.status.toString)
    }
  }

  test("the native project prints joined text and draws at startup, and its free scripts run only when called") {
    assertEquals(freeScripts(native), Seq("unused_code", "unused_code_2"))
    val Seq((startup, drawing, _), (unused, _, _), (_, turned, _)) = behaviour(native): @unchecked
    assert(startup.contains("Hallo 8"), startup)
    assert(drawing.nonEmpty)
    assert(!startup.contains("Hallo!"), "free scripts never run")
    assertEquals(unused.trim, "Hallo!")
    assertEquals(turned, List(it.evadid.core.datastructures.vectorShapes.svg.TurtleCommand.SetHeading(90.0)))
  }

  for (language <- Seq(Python, Java)) test(s"Snap -> $language -> Snap -> $language keeps the program") {
    val first = converted(native, language)
    val snap = converted(first, SnapLanguage)
    val again = converted(snap, language)
    for (state <- Seq(first, snap, again)) assertEquals(behaviour(state), behaviour(native), s"runs as the native project:\n$state")
    assertEquals(freeScripts(snap), freeScripts(native))
    val document = snap.toSnapStructured.model
    val hats = (document.root +: document.root.descendants).collect { case script: Script if script.x.nonEmpty => script.blocks.headOption.flatMap(_.selector) }
    assertEquals(hats.count(_.contains("receiveGo")), 1, s"one green-flag script and two free ones:\n${snap.toSnapXml}")
    assertEquals(hats.size, 3, snap.toSnapXml)
    assertEquals(text(again, language), text(converted(converted(again, SnapLanguage), language), language), "a second route changes nothing")
  }
}
