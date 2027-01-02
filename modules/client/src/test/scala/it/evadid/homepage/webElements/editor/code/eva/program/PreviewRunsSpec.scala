package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.airstream.ownership.ManualOwner
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.vm.execution.{BeProgramInterpreter, ExecutionOutcome}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import munit.FunSuite

/** Previews word why they show no complete run as the page does: a run stopped at a part that cannot run as the
  * console words it (decision D7 of docs/architecture/messages.md), any other problem after its heading.
  */
class PreviewRunsSpec extends FunSuite {
  private val texts: Map[LanguageMapContentId, String] = Map(
    InteractionEditorLabel.ProgramExecution("StoppedAt") -> "Stopped at code that cannot run: _",
    InteractionEditorLabel.ProgramData("Failed") -> "main() stopped with an error:",
    InteractionEditorLabel.ProgramData("Limit") -> "main() ran too long")

  private def now(shown: Signal[String]): String = {
    val owner = ManualOwner()
    try shown.observe(using owner).now()
    finally owner.killSubscriptions()
  }

  private def problem(message: String): String =
    now(PreviewRuns.problem(InteractionEditorLabel.ProgramData("Failed"), message, id => Val(texts(id))))

  test("a run ended by its steps or its time says so; a completed one says nothing") {
    def incomplete(outcome: ExecutionOutcome) = PreviewRuns.incomplete(outcome, id => Val(texts(id))).map(now)
    assertEquals(incomplete(ExecutionOutcome.LimitExceeded), Some("main() ran too long"))
    assertEquals(incomplete(ExecutionOutcome.TimedOut(MessageText.Untranslated("10 s"))), Some("main() ran too long"))
    assertEquals(incomplete(ExecutionOutcome.Completed), None)
  }

  test("a run stopped at a part that cannot run names that part in page words; other failures follow their heading") {
    assertEquals(problem(s"${BeProgramInterpreter.stoppedAt}while x:"), "Stopped at code that cannot run: while x:")
    assertEquals(problem("Traceback:\nEvaNotSupported: int y = = ;"), "Stopped at code that cannot run: int y = = ;")
    assertEquals(problem("division by zero"), "main() stopped with an error: division by zero")
  }
}
