package it.evadid.workbook.abstractions

import it.evadid.workbook.abstractions.InteractionFormat.{CopiedAnswer, LabeledCheckboxInteractionFormat, TextInteractionFormat}

class CopiedAnswerSpec extends munit.FunSuite {
  private val text = InteractionFormat.codecsFor(TextInteractionFormat)
  private val task = ElementId("copied-task")

  test("a copied answer reads back for its task, as another task's for a task of the same format") {
    val copied = text.answerText("Mein Text", task)
    assertEquals(text.readAnswer(copied, task), CopiedAnswer.ThisTask("Mein Text"))
    assertEquals(text.readAnswer(copied, ElementId("other-task")), CopiedAnswer.OtherTask("Mein Text"))
  }

  test("other text, another format's answer and an answer the format cannot read are none") {
    val checkbox = InteractionFormat.codecsFor(LabeledCheckboxInteractionFormat).answerText(true, task)
    assertEquals(text.readAnswer(checkbox, task), CopiedAnswer.Unreadable)
    assertEquals(text.readAnswer("Mein Text", task), CopiedAnswer.Unreadable)
    assertEquals(text.readAnswer("""{"format":"TextInteractionFormat","task":"copied-task","answer":{"words":[]}}""", task), CopiedAnswer.Unreadable)
  }
}
