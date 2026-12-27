package it.evadid.homepage.workbook

import it.evadid.workbook.abstractions.grading.GradingFixtures
import it.evadid.workbook.abstractions.grading.Assessment

import it.evadid.workbook.abstractions.{ElementId, WorkbookLabel}
import java.time.Instant

import it.evadid.workbook.elements.WorkbookContent

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{IconGradingAndScaffolding, InteractionInfoPanel}
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.grading.{GradedState, GradingResult, Verdict, WorkbookInteractionGrader}
import it.evadid.workbook.interactions.gpt.chat.{MessengerModel}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackState}
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.workbook.abstractions.FeedbackEntity
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
import scala.scalajs.js.Dynamic
import org.scalajs.dom.Event
import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.workbook.reports.GradedPart

class InteractionInfoPanelSpec extends EditorDomSuite {
  private def exercise = TextInputWithScaffoldingAndGrading(ElementId("info-icons"), LanguageMapContentId("test/task"),
    contentGrading = List("first", "second").map(id => ContentForLlmInteraction(LanguageMapContentId(s"test/$id"), Map.empty)),
    contentScaffolding = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))

  /** Whether a status icon shows `icon`. */
  private def shows(element: Element, icon: UiIcon): Boolean =
    Option(element.ref.querySelector(".ui-icon")).exists(_.getAttribute("style").contains(s"${icon.file}.svg"))

  test("grading icons count statuses and never expose private grading details") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, interaction,
      GradingReporter(GradedPart.whole(interaction), fullInfo.interactions))
    val cases = List(
      (List(Verdict.Correct, Verdict.Correct), UiIcon.GradingCorrect),
      (List(Verdict.Correct, Verdict.Incorrect), UiIcon.GradingPartial),
      (List(Verdict.Incorrect, Verdict.Incorrect), UiIcon.GradingIncorrect))
    cases.foreach { (statuses, expected) =>
      val results: Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]] = interaction.gradingElements.zip(statuses).map { (grader, status) =>
        grader -> GradingResult(grader, "", GradingFixtures.assessed(status, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("PRIVATE_FEEDBACK")))))
      }.toMap
      val element = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", results))))
      val close = mount(element)
      try {
        assert(shows(element, expected), clues(element.ref.outerHTML))
        assert(!element.ref.textContent.contains("PRIVATE_FEEDBACK"))
      } finally close()
    }
  }

  test("grading icons show errors and explicitly unrequested checks") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, interaction,
      GradingReporter(GradedPart.whole(interaction), fullInfo.interactions))
    val current: Map[WorkbookInteractionGrader[String, MessengerModel], GradingResult[String, MessengerModel]] =
      interaction.gradingElements.map(grader => grader -> GradingResult.completed(grader, "", Assessment(Verdict.Correct))).toMap
    val grader = interaction.gradingElements.head
    val error = current(grader).copy(state = GradingFixtures.failed("execution failure"))
    val complete = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", current.updated(grader, error)))))
    val closeComplete = mount(complete)
    try {
      assert(shows(complete, UiIcon.GradingError))
    } finally closeComplete()
    val unrequested = current(grader).copy(state = GradingFixtures.NotRequested)
    val missing = icons.gradingIcon(Val(GradingSummary(interaction.gradingElements, GradedState("", current.updated(grader, unrequested)))))
    val closeMissing = mount(missing)
    try assert(shows(missing, UiIcon.GradingUnrequested))
    finally closeMissing()
  }

  test("completed scaffolding remains available when the display language changes") {
    val interaction = exercise
    val icons = IconGradingAndScaffolding(fullInfo, interaction,
      GradingReporter(GradedPart.whole(interaction), fullInfo.interactions))
    val feedback = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Hinweis", English -> "Hint"))
    val saved = Hint[MessengerModel](feedback, FeedbackEntity.TestEntity, None)
    val element = icons.scaffoldingIcon(Val(ScaffoldingReport(FeedbackState.Ended(FeedbackOutcome.Completed(saved), Instant.now()))))
    val originalLanguage = fullInfo.signals.languageSelection.now().human
    val close = mount(element)
    try {
      fullInfo.displayControl.changeHumanLanguage(German)
      assertEquals(element.ref.getAttribute("data-tooltip"), "Hinweis")
      fullInfo.displayControl.changeHumanLanguage(English)
      assertEquals(element.ref.getAttribute("data-tooltip"), "Hint")
      assertEquals(saved.text, feedback)
    } finally {
      fullInfo.displayControl.changeHumanLanguage(originalLanguage);
      close()
    }
  }

  test("a status icon keeps its element and click handler while its report changes") {
    val report = Var(false)
    val activations = Var(0)
    val element = InteractionInfoPanel.statusIcon(fullInfo, "test-info", report.signal,
      (done: Boolean) => if done then UiIcon.GradingCorrect else UiIcon.GradingUnrequested,
      done => Val(if done then "done" else "open"), WorkbookLabel.GradingIcon("Label"), done => !done,
      () => activations.update(_ + 1))
    val close = mount(element)
    try {
      // The report changes between press and release, as when an editor writes its text on blur.
      report.set(true)
      assertEquals(element.ref.getAttribute("data-tooltip"), "done")
      // A finished report no longer looks clickable, but the icon still takes the click.
      assert(!element.ref.classList.contains("clickable"))
      element.ref.click()
      element.ref.dispatchEvent(Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
        Dynamic.literal(key = "Enter", bubbles = true)).asInstanceOf[Event])
      assertEquals(activations.now(), 2)
      assertEquals(element.ref.getAttribute("role"), "button")
    } finally close()
  }
}
