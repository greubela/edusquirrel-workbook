package it.evadid.vm.execution

import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.layer.Messages

class ExecutionOutcomeSpec extends munit.FunSuite {
  test("reasons are stored as texts; a reason stored in English words before reads as untranslated") {
    val outcomes = Seq[ExecutionOutcome](ExecutionOutcome.Unrunnable(Messages("RunNoCalls")),
      ExecutionOutcome.TimedOut(Messages("RunTimedOut", Messages.number(3))), ExecutionOutcome.Unrunnable(MessageText.Untranslated("NameError")),
      ExecutionOutcome.Failed("boom"), ExecutionOutcome.Completed)
    outcomes.foreach(outcome => assertEquals(JsonText.read[ExecutionOutcome](JsonText.write(outcome)), outcome))
    assertEquals(JsonText.read[ExecutionOutcome]("""{"$type":"Unrunnable","reason":"The program cannot be read."}"""),
      ExecutionOutcome.Unrunnable(MessageText.Untranslated("The program cannot be read.")))
    assertEquals(JsonText.read[ExecutionOutcome]("""{"$type":"TimedOut","reason":"The program did not finish within 3 seconds and was stopped."}"""),
      ExecutionOutcome.TimedOut(MessageText.Untranslated("The program did not finish within 3 seconds and was stopped.")))
  }
}
