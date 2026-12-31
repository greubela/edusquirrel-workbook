package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.abstractions.{ElementId, WorkbookLabel}
import it.evadid.workbook.abstractions.grading.{Assessment, GradedState, GradingFixtures, GradingResult, Verdict, WorkbookInteractionGrader}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.reports.{GradingSummary, InteractionProgress}
import org.scalajs.dom.HTMLButtonElement

class InteractionRailSpec extends EditorDomSuite {
  private def row(key: String, icon: Signal[UiIcon] = Val(UiIcon.Info), open: EventStream[Unit] = EventStream.empty) =
    InteractionRow(key, InteractionRow.Entry(icon, WorkbookLabel.InteractionRow("Test"), Val(key)),
      () => InteractionRow.Columns(span(cls := s"state-$key"), emptyMod, emptyMod), InteractionRow.Calls(open = open))

  private def entry(rail: Element, key: String) =
    rail.ref.querySelector(s".interaction-rail__entry[data-row='$key']").asInstanceOf[HTMLButtonElement]

  private def open(rail: Element): Seq[String] = {
    val states = rail.ref.querySelectorAll(".interaction-drawer [class^='state-']")
    (0 until states.length).map(states(_).getAttribute("class"))
  }

  test("a click opens a row below the interaction, another row's click replaces it and a second click closes it") {
    val rail = InteractionRail(fullInfo, Seq(row("a"), row("b")), Val(InteractionProgress.Interacted)).element
    val close = mount(rail)
    try {
      assertEquals(open(rail), Nil)
      entry(rail, "a").click()
      assertEquals(open(rail), Seq("state-a"))
      assertEquals(entry(rail, "a").getAttribute("aria-expanded"), "true")
      entry(rail, "b").click()
      assertEquals(open(rail), Seq("state-b"))
      assertEquals(entry(rail, "a").getAttribute("aria-expanded"), "false")
      entry(rail, "b").click()
      assertEquals(open(rail), Nil)
      assert(rail.ref.classList.contains("status-interacted"))
    } finally close()
  }

  test("a row asking to open opens unless another row is pinned") {
    val asks = new EventBus[Unit]
    val rail = InteractionRail(fullInfo, Seq(row("a", open = asks.events), row("b")), Val(InteractionProgress.Interacted)).element
    val close = mount(rail)
    try {
      asks.emit(())
      assertEquals(open(rail), Seq("state-a"))
      entry(rail, "b").click()
      asks.emit(())
      assertEquals(open(rail), Seq("state-b"), "a pinned row stays")
    } finally close()
  }

  test("an entry keeps its element while its icon follows the row") {
    val icon = Var(UiIcon.GradingUnrequested)
    val rail = InteractionRail(fullInfo, Seq(row("a", icon.signal)), Val(InteractionProgress.NotInteracted)).element
    val close = mount(rail)
    try {
      val before = entry(rail, "a")
      icon.set(UiIcon.GradingCorrect)
      assert(entry(rail, "a") eq before)
      assert(before.querySelector(".ui-icon").getAttribute("style").contains("grading-correct.svg"))
    } finally close()
  }

  test("the Test row's icon follows the overall result") {
    val interaction = TextInteraction(ElementId("rail-icons"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"),
      criteria = List("first", "second").map(id => ContentForLlmInteraction(LanguageMapContentId(s"test/$id"), Map.empty)))))
    def summary(verdicts: Verdict*) = {
      val results: Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]] =
        interaction.gradingElements.zip(verdicts).map((grader, verdict) => grader -> GradingResult.completed(grader, "", Assessment(verdict))).toMap
      GradingSummary(interaction.gradingElements, GradedState("", results))
    }
    assertEquals(TestRow.icon(summary(Verdict.Correct, Verdict.Correct)), UiIcon.GradingCorrect)
    assertEquals(TestRow.icon(summary(Verdict.Correct, Verdict.Incorrect)), UiIcon.GradingPartial)
    assertEquals(TestRow.icon(summary(Verdict.Incorrect, Verdict.Incorrect)), UiIcon.GradingIncorrect)
    assertEquals(TestRow.icon(summary(Verdict.Correct)), UiIcon.GradingUnrequested)
    val failed = summary(Verdict.Correct, Verdict.Correct)
    val grader = interaction.gradingElements.head
    assertEquals(TestRow.icon(GradingSummary(interaction.gradingElements, GradedState("", interaction.gradingElements.map(g =>
      g -> (if g == grader then GradingResult(g, "", GradingFixtures.failed("x")) else GradingResult.completed(g, "", Assessment(Verdict.Correct)))).toMap))),
      UiIcon.GradingError)
    assert(failed.status.passed)
  }
}
