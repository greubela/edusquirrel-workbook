package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.execution.BeProgramInterpreter
import it.evadid.workbook.abstractions.InteractionEditorLabel
import munit.FunSuite

/** Previews word why they show no complete run as the page does: a run stopped at a part that cannot run as the
  * console words it (decision D7 of docs/architecture/messages.md), any other problem after its heading.
  */
class PreviewRunsSpec extends FunSuite {
  private val texts: Map[LanguageMapContentId, String] = Map(
    InteractionEditorLabel.ProgramExecution("StoppedAt") -> "Stopped at code that cannot run: _",
    InteractionEditorLabel.ProgramData("Failed") -> "main() stopped with an error:")

  private def problem(message: String): String = {
    val owner = ManualOwner()
    try PreviewRuns.problem(InteractionEditorLabel.ProgramData("Failed"), message, id => Val(texts(id))).observe(using owner).now()
    finally owner.killSubscriptions()
  }

  test("a run stopped at a part that cannot run names that part in page words; other failures follow their heading") {
    assertEquals(problem(s"${BeProgramInterpreter.stoppedAt}while x:"), "Stopped at code that cannot run: while x:")
    assertEquals(problem("Traceback:\nEvaNotSupported: int y = = ;"), "Stopped at code that cannot run: int y = = ;")
    assertEquals(problem("division by zero"), "main() stopped with an error: division by zero")
  }
}
