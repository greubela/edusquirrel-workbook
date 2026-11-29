package it.evadid.homepage.workbook

import java.time.Instant


import it.evadid.core.datastructures.language.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{IconGradingAndScaffolding, InteractionInfoPanel, InteractionInfoPanelIcons}
import it.evadid.workbook.abstractions.grading.{GradedState, GradingResult, GradingStatus, WorkbookInteractionGrader}
import it.evadid.core.datastructures.chat.MessengerModel
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction

class InteractionInfoPanelSpec extends EditorDomSuite {
  private def exercise = TextInputWithScaffoldingAndGrading("info-icons", LanguageMapContentId("test/task"),
    contentGrading = List("first", "second").map(id => ContentForLlmInteraction(LanguageMapContentId(s"test/$id"), Map.empty)),
    contentScaffolding = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))

  test("grading icons count statuses and never expose private grading details") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, LaminarRenderHelper(fullInfo), interaction,
      it.evadid.homepage.control.info.interaction.GradingReporter(interaction, fullInfo.interactions))
    val cases = List(
      (List(GradingStatus.Correct, GradingStatus.Correct), "grading-icon-thumbs-up-path"),
      (List(GradingStatus.Correct, GradingStatus.Incorrect), "grading-icon-hand-path"),
      (List(GradingStatus.Incorrect, GradingStatus.Incorrect), "grading-icon-thumbs-down-path"))
    cases.foreach { (statuses, expected) =>
      val results: Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]] = interaction.gradingElements.zip(statuses).map { (grader, status) =>
        grader -> GradingResult(grader, "", status, Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("PRIVATE_FEEDBACK"))), None, Instant.now())
      }.toMap
      val element = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", results))))
      val close = mount(element)
      try {
        assert(element.ref.querySelector(s".$expected") != null, clues(element.ref.outerHTML))
        assert(!element.ref.textContent.contains("PRIVATE_FEEDBACK"))
        assertEquals(element.ref.querySelectorAll("[style]").length, 0)
      } finally close()
    }
  }

  test("grading icons show errors and explicitly unrequested checks") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, LaminarRenderHelper(fullInfo), interaction,
      it.evadid.homepage.control.info.interaction.GradingReporter(interaction, fullInfo.interactions))
    val current: Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]] =
      interaction.gradingElements.map(grader => grader -> GradingResult(grader, "", GradingStatus.Correct)).toMap
    val grader = interaction.gradingElements.head
    val error = current(grader).copy(gradingStatus = GradingStatus.TestError(it.evadid.distribution.command.SerializedException("execution failure")))
    val complete = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", current.updated(grader, error)))))
    val closeComplete = mount(complete)
    try {
      assert(complete.ref.querySelector(".grading-error-path") != null)
    } finally closeComplete()
    val unrequested = current(grader).copy(gradingStatus = GradingStatus.NotRequested)
    val missing = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", current.updated(grader, unrequested)))))
    val closeMissing = mount(missing)
    try assert(missing.ref.querySelector(".grading-start-path") != null)
    finally closeMissing()
  }

  test("completed scaffolding remains available when the display language changes") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, LaminarRenderHelper(fullInfo), interaction,
      it.evadid.homepage.control.info.interaction.GradingReporter(interaction, fullInfo.interactions))
    val feedback = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Hinweis", English -> "Hint"))
    val saved = ScaffoldingResult[String, it.evadid.core.datastructures.chat.MessengerModel]("", ScaffoldingStatus.ScaffoldingFeedback(feedback), FeedbackEntity.TestEntity, None)
    val element = icons.scaffoldingIcon(Val(ScaffoldingReport(Some(saved))))
    val originalLanguage = fullInfo.signals.currentLanguage.now()
    val close = mount(element)
    try {
      fullInfo.displayControl.changeHumanLanguage(German)
      assertEquals(element.ref.getAttribute("data-tooltip"), "Hinweis")
      fullInfo.displayControl.changeHumanLanguage(English)
      assertEquals(element.ref.getAttribute("data-tooltip"), "Hint")
      assert(element.ref.querySelector(".scaffolding-info-svg-fully") != null, clues(element.ref.outerHTML))
      assertEquals(saved.scaffoldingStatus, ScaffoldingStatus.ScaffoldingFeedback(feedback))
    } finally { fullInfo.displayControl.changeHumanLanguage(originalLanguage); close() }
  }

  test("a status icon keeps its element and click handler while its report changes") {
    val report = Var(false)
    val activations = Var(0)
    val element = InteractionInfoPanel.statusIcon(fullInfo, "test-info", report.signal,
      (done: Boolean) => if done then ("done", () => InteractionInfoPanelIcons.createGradingAllPassed())
        else ("open", () => InteractionInfoPanelIcons.createGradingUnrequested()),
      done => Val(if done then "done" else "open"), "basic/gradingInfoLabel", () => activations.update(_ + 1))
    val close = mount(element)
    try {
      val svg = element.ref.querySelector("svg")
      // The report changes between press and release, as when an editor writes its text on blur.
      report.set(true)
      assert(element.ref.querySelector("svg") ne svg, "the SVG follows the report")
      assertEquals(element.ref.getAttribute("data-tooltip"), "done")
      element.ref.click()
      element.ref.dispatchEvent(scala.scalajs.js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
        scala.scalajs.js.Dynamic.literal(key = "Enter", bubbles = true)).asInstanceOf[org.scalajs.dom.Event])
      assertEquals(activations.now(), 2)
      assertEquals(element.ref.getAttribute("role"), "button")
    } finally close()
  }
}
