package it.evadid.homepage.workbook

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.webElements.InteractionEditorTexts
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders, ProgrammingPermissionsGrader, ProgramStructure}
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.workbook.sync.{UpdateImportance}
import scala.concurrent.ExecutionContext.Implicits.global

import it.evadid.workbook.elements.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.reports.{GradingSummary, GradingTexts}
import it.evadid.workbook.reports.GradingSummary.Group
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation}
import it.evadid.homepage.control.info.interaction.GradingReporter
import java.time.{Duration, Instant, LocalDateTime}
import com.raquo.laminar.api.L.div
import com.raquo.laminar.api.L
import scala.scalajs.js.Dynamic
import org.scalajs.dom.{Element, HTMLButtonElement}
import it.evadid.workbook.history.InteractionState
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{InteractionRail, InteractionRows}
import it.evadid.core.util.time.{InfoUtil, LocalZone}
import it.evadid.workbook.reports.GradedPart

class InteractionFeedbackViewsSpec extends EditorDomSuite {
  // Shown in local time, so the fixture is a local wall time.
  private val date = LocalZone.instantOf(LocalDateTime.of(2026, 11, 15, 12, 30))

  private def grader(id: String, hidden: Boolean = false) = ProgrammingUnitTestGrader(id, s"assert '$id'",
    if hidden then GradingImportance.HIDDEN_TEST else GradingImportance.REQUIRED_TEST)

  private def feedback = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Öffentliche Rückmeldung", English -> "Public feedback"))

  test("summary counts public and hidden outcomes, groups partial results, and counts missing authored tests") {
    val graders = List(grader("ok"), grader("hidden-ok", true), grader("partial"), grader("hidden-bad", true),
      grader("pending"), grader("error", true), grader("unrequested"), grader("missing"))
    val statuses: List[FeedbackState[Assessment[AdditionalProgrammingTestInfo]]] = List(GradingFixtures.assessed(Verdict.Correct), GradingFixtures.assessed(Verdict.Correct),
      GradingFixtures.assessed(Verdict.PartiallyCorrect), GradingFixtures.assessed(Verdict.Incorrect), GradingFixtures.pending(),
      GradingFixtures.failed("private execution error"), GradingFixtures.NotRequested)
    val state: ProgrammingState = ProgrammingState.fromRaw("forward(10)", Python)
    val results = graders.zip(statuses).map((g, status) => GradingResult(g, state, status))
    val obsolete = GradingResult(grader("removed-grader"), state, GradingFixtures.assessed(Verdict.Correct))
    val stale = GradingResult(graders.last, ProgrammingState.fromRaw("forward(999)", Python), GradingFixtures.assessed(Verdict.Correct))
    val summary = GradingSummary(graders, GradedState(state, (results ++ List(obsolete, stale)).map(result => result.grader -> result).toMap))
    assertEquals(summary.correct, 2)
    assertEquals(summary.total, 8)
    assertEquals(summary.in(Group.Incorrect).size, 2)
    assertEquals(summary.visibleIn(Group.Correct).size, 1)
    assertEquals(summary.visibleIn(Group.Error).size, 0)
    assertEquals(summary.in(Group.NotRequested).size, 2)
    assertEquals(summary.unavailable, 4)
  }

  test("sidebar omits hidden details, updates public feedback language, and keeps its list across result updates") {
    val public = grader("public-description")
    val hidden = grader("SECRET-HIDDEN-DESCRIPTION", true)
    val exercise = ProgrammingExercise.free(ElementId("feedback-sidebar"), graders = ProgrammingGraders(List(public, hidden)))
    inOpenWorkbook(exercise) {
      val source = fullInfo.interactions.currentValue(exercise)
      val publicResult = GradingResult(public, source, GradingFixtures.assessed(Verdict.Correct, date, feedback = Some(WorkbookContent(feedback))))
      val hiddenResult = GradingResult(hidden, source, GradingFixtures.assessed(Verdict.Correct, Instant.parse("1999-01-01T01:02:03Z"), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("SECRET-HIDDEN-FEEDBACK")))))
      fullInfo.interactions.updateHistory(exercise)(_.addGradings(List(publicResult, hiddenResult)))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)).getDomElement()
      val previous = fullInfo.signals.languageSelection.now().human
      fullInfo.displayControl.changeHumanLanguage(German)
      val close = mount(sidebar)
      try {
        val entries = sidebar.ref.querySelector(".side-panel-grading .feedback-entries")
        assert(entries != null, "the sidebar always shows the results in its grading card")
        assert(sidebar.ref.textContent.contains("Öffentliche Rückmeldung"))
        val time = sidebar.ref.querySelector(".feedback-entry .feedback-date")
        assertEquals(time.textContent, InfoUtil.datetimeFormattedForHumans(date), "the public result's time, as every time is shown")
        assert(!sidebar.ref.outerHTML.contains("SECRET-HIDDEN"))
        assert(!sidebar.ref.outerHTML.contains("1999-01-01"))
        val rows = sidebar.ref.querySelectorAll(".feedback-entry")
        assertEquals(rows.length, exercise.gradingElements.size)
        assert(rows(1).textContent.toLowerCase.contains("feedbackpanel-hiddentest"), clues(rows(1).textContent)) // the hidden-test label, not its description
        assertEquals(rows(1).querySelectorAll(".feedback-date, .feedback-text").length, 0)
        fullInfo.displayControl.changeHumanLanguage(English)
        assert(sidebar.ref.textContent.contains("Public feedback"))
        val changed = publicResult.copy(state = GradingFixtures.assessed(Verdict.Incorrect, date.plus(Duration.ofMinutes(1)), feedback = publicResult.feedbackInformation))
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(changed))
        assert(sidebar.ref.querySelector(".side-panel-grading .feedback-entries") eq entries, "a result update keeps the list")
        assertEquals(sidebar.ref.querySelectorAll(".feedback-entry.feedback-status--incorrect").length, 1)
        assertEquals(sidebar.ref.querySelector(".feedback-score-chip").textContent, s"1/${exercise.gradingElements.size}")
      } finally {
        close();
        fullInfo.displayControl.changeHumanLanguage(previous)
      }
    }
  }

  test("a permission check is titled by its label, not its test ID") {
    val config = ProgrammingEditorConfig.allLibraries.copy(allowedCommands = Some(Set(BeCallableReference.turtle("forward"))))
    // The answer is the starting program, so the result is the current answer's.
    val program = ProgrammingState.fromRaw("left(90)\n", Python, config.allowedDependencies.toSet)
    val exercise = ProgrammingExercise(ElementId("feedback-permissions"), program, config, ProgrammingGraders())
    val permissions = exercise.gradingElements.collectFirst { case grader: ProgrammingPermissionsGrader => grader }.get
    permissions.resultFor(program, ExecutionContextInformation.default).map { result =>
      inOpenWorkbook(exercise) {
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(result))
        val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)).getDomElement()
        val close = mount(sidebar)
        try {
          val shown = sidebar.ref.textContent.toLowerCase
          assert(shown.contains(ProgrammingPermissionsGrader.description.entryKey.toLowerCase), clues(shown))
          assert(!shown.contains(permissions.testId.toLowerCase), clues(shown))
        } finally close()
      }
    }
  }

  test("a permission check's feedback lists the elements the program may not use by their labels or as written in code") {
    import ProgrammingPermissionsGrader.Violation
    def text(id: LanguageMapContentId) = L.Val(InteractionEditorTexts(id))

    val found = Seq(Violation.Structure(ProgramStructure.WhileLoop), Violation.Command("left"), Violation.UnknownDependency("math.sqrt"))
    val shown = L.Val(InteractionEditorTexts.messagesIn(English)(GradingTexts.notPermitted(found)))
    val listed = found.map(_.label.fold(text(_).now(), identity))
    assertEquals(listed.drop(1), Seq("left", "math.sqrt"))
    assertEquals(shown.observe(using L.unsafeWindowOwner).now(),
      InteractionEditorTexts.english(ProgrammingPermissionsGrader.failed.entryKey).filledIn(Seq(listed.mkString(", "))))
  }

  /** The rail of `exercise` with its standard rows, reporting through `reporter`. */
  private def rail[F <: it.evadid.workbook.abstractions.InteractionFormat](exercise: it.evadid.workbook.abstractions.WorkbookInteractionElement[F], reporter: GradingReporter): L.Element =
    InteractionRail(fullInfo, InteractionRows.of(fullInfo, exercise, reporter, Nil), reporter.report.map(_.progress)).element

  private def open(root: Element, key: String): Unit =
    root.querySelector(s".interaction-rail__entry[data-row='$key']").asInstanceOf[HTMLButtonElement].click()

  test("the Test row lists the results of the editor sidebar from the shared reporter") {
    val tests = List(grader("first"), grader("second"), grader("secret", true))
    val exercise = ProgrammingExercise.free(ElementId("feedback-shared-source"), graders = ProgrammingGraders(tests))
    inOpenWorkbook(exercise) {
      val reporter = GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)
      val overview = rail(exercise, reporter)
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, reporter).getDomElement()
      val close = mount(div(overview, sidebar))

      def rows(root: Element) = (0 until root.querySelectorAll(".feedback-entry").length)
        .map(i => root.querySelectorAll(".feedback-entry")(i)).map(row => row.getAttribute("class") -> row.textContent)

      try {
        open(overview.ref, "test")
        assertEquals(rows(overview.ref).size, 0, "an unchecked answer shows no results")
        val statuses = List(Verdict.Correct, Verdict.PartiallyCorrect, Verdict.Incorrect)
        fullInfo.interactions.updateHistory(exercise)(_.addGradings(tests.zip(statuses).map((test, status) =>
          GradingResult(test, fullInfo.interactions.currentValue(exercise), GradingFixtures.assessed(status, date, feedback = Some(WorkbookContent(feedback)))))))
        // The required tests (hidden ones included) are checked; the optional permissions check has not run.
        assertEquals(rows(overview.ref), rows(sidebar.ref).take(3))
        assertEquals(rows(overview.ref).map(_._1.split(' ').last), Seq("feedback-status--correct", "feedback-status--partial", "feedback-status--incorrect"))
        assertEquals(overview.ref.querySelectorAll(".interaction-drawer .feedback-bar-result__dot").length, 3)
        assert(sidebar.ref.querySelector(".side-panel-grading .feedback-entry") != null, "the sidebar always shows the results")
      } finally close()
    }
  }

  test("sidebar never presents old feedback as a result for a changed answer") {
    val test = grader("visible")
    val exercise = ProgrammingExercise.free(ElementId("feedback-current-answer"), graders = ProgrammingGraders(List(test)))
    inOpenWorkbook(exercise) {
      fullInfo.interactions.updateHistory(exercise)(_.addGrading(GradingResult(test, fullInfo.interactions.currentValue(exercise), GradingFixtures.assessed(Verdict.Correct, Instant.now(), feedback = Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("FEEDBACK-FOR-OLD-ANSWER")))))))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)).getDomElement()
      val close = mount(sidebar)
      try {
        assert(sidebar.ref.textContent.contains("FEEDBACK-FOR-OLD-ANSWER"))
        val next = ProgrammingState.fromRaw("forward(20)", Python)
        fullInfo.interactions.updateHistory(exercise)(_.addState(InteractionState(
          next, UpdateImportance.MAJOR, date.plus(Duration.ofHours(1)))))
        assert(!sidebar.ref.textContent.contains("FEEDBACK-FOR-OLD-ANSWER"))
        assertEquals(sidebar.ref.querySelectorAll(".feedback-entry.feedback-status--neutral").length, 1)
        assertEquals(sidebar.ref.querySelectorAll(".feedback-entry .feedback-date").length, 0)
      } finally close()
    }
  }
  test("available hints open automatically and can be requested") {
    import it.evadid.workbook.interactions.basic.TextInteraction
    import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
    import it.evadid.workbook.abstractions.FeedbackEntity
    val exercise = TextInteraction(ElementId("hint-sidebar"), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), hints = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))))
    inOpenWorkbook(exercise) {
      fullInfo.interactions.updateHistory(exercise)(
        HintHistories.shown(_, "", LanguageMap.universalMap[HumanLanguage]("PUBLIC-HINT"), exercise.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, date))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(GradedPart.whole(exercise), fullInfo.interactions)).getDomElement()
      val close = mount(sidebar)
      try {
        assert(sidebar.ref.querySelector(".side-panel-hints .feedback-hint-text").textContent.contains("PUBLIC-HINT"))
        val request = sidebar.ref.querySelector("button.scaffolding-info").asInstanceOf[HTMLButtonElement]
        assert(!request.disabled)
      } finally close()
    }
  }


  test("the hint row shows the latest card, steps back to earlier ones, and offers the next until all are shown") {
    import it.evadid.workbook.interactions.basic.TextInteraction
    import it.evadid.workbook.abstractions.FeedbackEntity
    val exercise = TextInteraction(ElementId("hint-cards"), hintCards = Seq(LanguageMapContentId("test/card0"), LanguageMapContentId("test/card1")))
    val cards = exercise.scaffoldingElements.head.reference
    inOpenWorkbook(exercise) {
      val overview = rail(exercise, GradingReporter(GradedPart.whole(exercise), fullInfo.interactions))
      val close = mount(overview)
      def shown = overview.ref.querySelector(".interaction-drawer .feedback-hint-text").textContent
      def request = overview.ref.querySelectorAll(".interaction-drawer__column")(2).querySelector("button").asInstanceOf[HTMLButtonElement]
      def card(text: String, at: Instant) = fullInfo.interactions.updateHistory(exercise)(
        HintHistories.shown(_, "", LanguageMap.universalMap[HumanLanguage](text), cards, FeedbackEntity.AuthoredEntity, at))
      try {
        open(overview.ref, "hint")
        card("FIRST-CARD", date)
        assertEquals(shown, "FIRST-CARD")
        assert(!request.disabled, "the next card can be asked for")
        card("SECOND-CARD", date.plusSeconds(1))
        assertEquals(shown, "SECOND-CARD")
        assert(request.disabled, "no card is left")
        overview.ref.querySelector(".interaction-drawer__source .interaction-drawer__icon-button").asInstanceOf[HTMLButtonElement].click()
        assertEquals(shown, "FIRST-CARD")
      } finally close()
    }
  }

}
