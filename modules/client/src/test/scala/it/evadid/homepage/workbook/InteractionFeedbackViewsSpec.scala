package it.evadid.homepage.workbook

import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise, ProgrammingGraders, ProgrammingPermissionsGrader, ProgramStructure}
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.workbook.sync.{UpdateImportance}
import scala.concurrent.ExecutionContext.Implicits.global

import it.evadid.core.datastructures.language.WorkbookContent

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.reports.GradingSummary
import it.evadid.workbook.reports.GradingSummary.Group
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.editorSidePanel.InteractionInfoSidebar
import it.evadid.vm.test.ProgrammingTestSuite
import it.evadid.workbook.abstractions.grading.*
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.{ProgrammingUnitTestGrader}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.homepage.control.info.interaction.GradingReporter
import java.time.{Duration, Instant, LocalDateTime}
import com.raquo.laminar.api.L.div
import com.raquo.laminar.api.L
import scala.scalajs.js.Dynamic
import org.scalajs.dom.{Element, HTMLButtonElement}
import it.evadid.workbook.history.InteractionState
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.{InteractionFeedbackPanel, InteractionFeedbackView}
import it.evadid.distribution.command.SerializedException
import it.evadid.core.util.LocalZone

class InteractionFeedbackViewsSpec extends EditorDomSuite {
  // Shown in local time, so the fixture is a local wall time.
  private val date = LocalZone.instantOf(LocalDateTime.of(2026, 11, 15, 12, 30))

  private def grader(id: String, hidden: Boolean = false) = ProgrammingUnitTestGrader(id, s"assert '$id'",
    if hidden then GradingImportance.HIDDEN_TEST else GradingImportance.REQUIRED_TEST)

  private def feedback = LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(German -> "Öffentliche Rückmeldung", English -> "Public feedback"))

  test("summary counts public and hidden outcomes, groups partial results, and counts missing authored tests") {
    val graders = List(grader("ok"), grader("hidden-ok", true), grader("partial"), grader("hidden-bad", true),
      grader("pending"), grader("error", true), grader("unrequested"), grader("missing"))
    val statuses = List(GradingStatus.Correct, GradingStatus.Correct, GradingStatus.PartiallyCorrect,
      GradingStatus.Incorrect, GradingStatus.NotFinished,
      GradingStatus.TestError(SerializedException("private execution error")), GradingStatus.NotRequested)
    val state: ProgrammingState = ProgrammingState.fromRaw("forward(10)", Python)
    val results = graders.zip(statuses).map((g, status) => GradingResult(g, state, status))
    val obsolete = GradingResult(grader("removed-grader"), state, GradingStatus.Correct)
    val stale = GradingResult(graders.last,
      ProgrammingState.fromRaw("forward(999)", Python), GradingStatus.Correct)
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
    val exercise = ProgrammingExercise.free("feedback-sidebar", graders = ProgrammingGraders(Some(ProgrammingTestSuite(List(public, hidden))).toSeq.flatMap(_.graders)))
    inOpenWorkbook(exercise) {
      val source = fullInfo.interactions.currentValue(exercise)
      val publicResult = GradingResult(public, source, GradingStatus.Correct, Some(WorkbookContent(feedback)), None, date)
      val hiddenResult = GradingResult(hidden, source, GradingStatus.Correct, Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("SECRET-HIDDEN-FEEDBACK"))), None, Instant.parse("1999-01-01T01:02:03Z"))
      fullInfo.interactions.updateHistory(exercise)(_.addGradings(List(publicResult, hiddenResult)))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(exercise, fullInfo.interactions)).getDomElement()
      val previous = fullInfo.signals.languageSelection.now().human
      fullInfo.displayControl.changeHumanLanguage(German)
      val close = mount(sidebar)
      try {
        val entries = sidebar.ref.querySelector(".side-panel-grading .feedback-entries")
        assert(entries != null, "the sidebar always shows the results in its grading card")
        assert(sidebar.ref.textContent.contains("Öffentliche Rückmeldung"))
        val time = sidebar.ref.querySelector(".feedback-entry .feedback-date")
        assertEquals(time.textContent, "12:30")
        assert(!sidebar.ref.outerHTML.contains("SECRET-HIDDEN"))
        assert(!sidebar.ref.outerHTML.contains("1999-01-01"))
        val rows = sidebar.ref.querySelectorAll(".feedback-entry")
        assertEquals(rows.length, exercise.gradingElements.size)
        assert(rows(1).textContent.toLowerCase.contains("feedbackpanel-hiddentest"), clues(rows(1).textContent)) // the hidden-test label, not its description
        assertEquals(rows(1).querySelectorAll(".feedback-date, .feedback-text").length, 0)
        fullInfo.displayControl.changeHumanLanguage(English)
        assert(sidebar.ref.textContent.contains("Public feedback"))
        val changed = publicResult.copy(gradingStatus = GradingStatus.Incorrect, gradingTime = date.plus(Duration.ofMinutes(1)))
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
    val exercise = ProgrammingExercise("feedback-permissions", program, config, ProgrammingGraders())
    val permissions = exercise.gradingElements.collectFirst { case grader: ProgrammingPermissionsGrader => grader }.get
    permissions.gradeStateSafe(program, true, UpdateImportance.MAJOR, ExecutionContextInformation.default).map { result =>
      inOpenWorkbook(exercise) {
        fullInfo.interactions.updateHistory(exercise)(_.addGrading(result))
        val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(exercise, fullInfo.interactions)).getDomElement()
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
    val english = ujson.read(Dynamic.global.selectDynamic("require")("fs")
        .readFileSync("resources/languageMaps/eva/interactionEditor/map-en.json", "utf8").asInstanceOf[String]).obj
      .collect { case (key, ujson.Str(value)) => key.toLowerCase -> value }.toMap

    def text(id: LanguageMapContentId) = L.Val(english(id.entryKey))

    val found = Seq(Violation.Structure(ProgramStructure.WhileLoop), Violation.Command("left"), Violation.UnknownDependency("math.sqrt"))
    val shown = InteractionFeedbackView.notPermitted(found, text)
    val listed = found.map(_.label.fold(text(_).now(), identity))
    assertEquals(listed.drop(1), Seq("left", "math.sqrt"))
    assertEquals(shown.observe(using L.unsafeWindowOwner).now(),
      english(ProgrammingPermissionsGrader.failed.entryKey).replace("{elements}", listed.mkString(", ")))
  }

  test("overview panel and editor sidebar render the same results from the shared reporter") {
    val tests = List(grader("first"), grader("second"), grader("secret", true))
    val exercise = ProgrammingExercise.free("feedback-shared-source", graders = ProgrammingGraders(Some(ProgrammingTestSuite(tests)).toSeq.flatMap(_.graders)))
    inOpenWorkbook(exercise) {
      val reporter = GradingReporter(exercise, fullInfo.interactions)
      val overview = InteractionFeedbackPanel(fullInfo, exercise, reporter).getDomElement()
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, reporter).getDomElement()
      val close = mount(div(overview, sidebar))

      def rows(root: Element) = (0 until root.querySelectorAll(".feedback-entry").length)
        .map(i => root.querySelectorAll(".feedback-entry")(i)).map(row => row.getAttribute("class") -> row.textContent)

      try {
        assertEquals(rows(overview.ref).size, exercise.gradingElements.size)
        assert(rows(overview.ref).forall(_._1.contains("feedback-status--neutral")))
        val statuses = List(GradingStatus.Correct, GradingStatus.PartiallyCorrect, GradingStatus.Incorrect)
        fullInfo.interactions.updateHistory(exercise)(_.addGradings(tests.zip(statuses).map((test, status) =>
          GradingResult(test, fullInfo.interactions.currentValue(exercise), status, Some(WorkbookContent(feedback)), None, date))))
        assertEquals(rows(overview.ref), rows(sidebar.ref))
        assertEquals(rows(overview.ref).map(_._1.split(' ').last), Seq("feedback-status--correct", "feedback-status--partial", "feedback-status--incorrect", "feedback-status--neutral"))
        assertEquals(overview.ref.querySelector(".feedback-score-chip").textContent, sidebar.ref.querySelector(".feedback-score-chip").textContent)
        assert(sidebar.ref.querySelector(".side-panel-grading .feedback-entry") != null, "the sidebar always shows the results")
      } finally close()
    }
  }

  test("sidebar never presents old feedback as a result for a changed answer") {
    val test = grader("visible")
    val exercise = ProgrammingExercise.free("feedback-current-answer", graders = ProgrammingGraders(Some(ProgrammingTestSuite(List(test))).toSeq.flatMap(_.graders)))
    inOpenWorkbook(exercise) {
      fullInfo.interactions.updateHistory(exercise)(_.addGrading(GradingResult(test, fullInfo.interactions.currentValue(exercise), GradingStatus.Correct, Some(WorkbookContent(LanguageMap.universalMap[HumanLanguage]("FEEDBACK-FOR-OLD-ANSWER"))), None, Instant.now())))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(exercise, fullInfo.interactions)).getDomElement()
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
  test("available hints open automatically and disabled interactions cannot request feedback") {
    import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
    import TextInputWithScaffoldingAndGrading.ContentForLlmInteraction
    import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
    import it.evadid.workbook.abstractions.FeedbackEntity
    import it.evadid.core.datastructures.chat.MessengerModel
    val exercise = TextInputWithScaffoldingAndGrading("hint-sidebar", LanguageMapContentId("test/task"),
      contentGrading = Nil, contentScaffolding = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)))
    inOpenWorkbook(exercise) {
      val saved = ScaffoldingResult[String, MessengerModel]("", ScaffoldingStatus.ScaffoldingFeedback(
        LanguageMap.universalMap[HumanLanguage]("PUBLIC-HINT")), FeedbackEntity.TestEntity, None, date)
      fullInfo.interactions.updateHistory(exercise)(_.addScaffolding(saved))
      val sidebar = InteractionInfoSidebar(fullInfo, exercise, GradingReporter(exercise, fullInfo.interactions)).getDomElement()
      val close = mount(sidebar)
      try {
        assert(sidebar.ref.querySelector(".side-panel-hints .feedback-hint-text").textContent.contains("PUBLIC-HINT"))
        val request = sidebar.ref.querySelector("button.scaffolding-info").asInstanceOf[HTMLButtonElement]
        assert(!request.disabled)
        exercise.isDisabledState.set(true)
        assert(request.disabled)
      } finally close()
    }
  }

}
