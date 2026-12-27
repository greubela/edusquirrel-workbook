package it.evadid.homepage.control.info

import it.evadid.workbook.abstractions.grading.GradingFixtures

import it.evadid.core.datastructures.language.{AppLanguage, LanguageSelection}

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import com.raquo.laminar.api.L.*
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.core.datastructures.language.control.LanguageMapStorage
import it.evadid.workbook.session.user.{AllUserInfo, UserConfig}
import it.evadid.homepage.control.info.interaction.{GradingReporter, SyncReporter}
import it.evadid.workbook.reports.{GradingAction, GradingSummary, InteractionReport}
import it.evadid.homepage.control.model.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.abstractions.{ElementId, FeedbackEntity, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{Assessment, GradingResult, Verdict}
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.homepage.workbook.HintHistories
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.history.InteractionState
import it.evadid.workbook.sync.{SyncInformationWithContext, UpdateImportance}
import it.evadid.workbook.reports.{InteractionSyncReport, ScaffoldingReport}
import java.time.{LocalDateTime, ZoneOffset}

class InteractionReportersSpec extends EditorDomSuite {
  private val at = LocalDateTime.of(2026, 11, 19, 12, 0).toInstant(ZoneOffset.UTC)

  private def exercise(id: String) = TextInteraction(ElementId(id), llm = Some(TextInteraction.LlmHelp(LanguageMapContentId("test/task"), hints = Some(ContentForLlmInteraction(LanguageMapContentId("test/hint"), Map.empty)), criteria = Seq(ContentForLlmInteraction(LanguageMapContentId("test/check"), Map.empty)))))

  private def workbook(elements: Seq[WorkbookInteractionElement[? <: InteractionFormat]]): AllWorkbookInfo = {
    val section = WorkbookSection(ElementId("section"), WorkbookSection.WorkbookSectionMetadata(LanguageMapContentId("test/section")), elements)
    AllWorkbookInfo(Workbook(ElementId("workbook"), Workbook.WorkbookMetadata(Set.empty, Set.empty,
      LanguageMapContentId("test/title"), LanguageConfig(Seq(English, German))), Seq(section)), WorkbookConfig(Some(section)), Map.empty)
  }

  private def info(workbook: AllWorkbookInfo) = FullInfo(HomepageInfo(LanguageSelection(English, AppLanguage.Python), Some(workbook), None,
    AllDisplayInfo(false, None), LanguageMapStorage.empty))

  /** Records a grading of `element`'s answer; the page ignores it unless the element's workbook is open. */
  private def complete(page: FullInfo, element: TextInteraction, state: java.time.Instant => FeedbackState[Assessment[MessengerModel]], offset: Long): Unit =
    page.interactions.updateHistory(element)(_.addGrading(GradingResult(element.gradingElements.head, page.interactions.currentValue(element), state(at.plusSeconds(offset)))))

  test("registry covers all formats and reuses entries across UI and user changes") {
    val element = exercise("shared")
    val other = TextInteraction(ElementId("text"))
    val loaded = workbook(Seq(element, other))
    val full = info(loaded)
    val registry = full.reporters.all
    val initial = registry.now()
    assertEquals(initial.keySet, Set[WorkbookInteractionElement[? <: InteractionFormat]](element, other))
    val reporter = full.reporters.reportersFor(element)
    assert(reporter eq initial(element))
    full.homepage.updateLanguageSelection(_.withHuman(German))
    full.homepage.updateDisplay(_ => AllDisplayInfo(true, None))
    full.state.switchWorkbook(Some(loaded.copy(config = WorkbookConfig(None))))
    val user = AllUserInfo.createNewUser("Student", "test@example.invalid", UserConfig(Seq.empty, true))
    full.state.switchUser(Some(user))
    assert(registry.now() eq initial)
    assert(full.reporters.reportersFor(element).grading eq reporter.grading)
    val owner = new ManualOwner
    try {
      val sync = reporter.sync.report.observe(using owner)
      assertEquals(sync.now().status, SyncReporter.Status.Disabled)
      full.state.switchUser(None)
      assert(reporter.sync eq full.reporters.reportersFor(element).sync)
      assertEquals(sync.now().status, SyncReporter.Status.Disabled)
    } finally owner.killSubscriptions()
  }

  test("simultaneous views receive the same snapshot and remounting reads current history") {
    val element = exercise("once")
    val full = info(workbook(Seq(element)))
    val reporter = full.reporters.reportersFor(element).grading
    val firstOwner = new ManualOwner
    val secondOwner = new ManualOwner
    val first = Var(Option.empty[InteractionReport[?]])
    val second = Var(Option.empty[InteractionReport[?]])
    reporter.report.foreach(value => first.set(Some(value)))(using firstOwner)
    reporter.report.foreach(value => second.set(Some(value)))(using secondOwner)
    assert(first.now().get eq second.now().get)
    complete(full, element, GradingFixtures.assessed(Verdict.Correct, _), 1)
    assert(first.now().get eq second.now().get)
    assertEquals(first.now().get.grading.correct, 1)
    assert(first.now().get.grading.status.passed)
    firstOwner.killSubscriptions()
    secondOwner.killSubscriptions()
    complete(full, element, GradingFixtures.assessed(Verdict.Incorrect, _), 2)
    assert(first.now().get.grading.status.passed)
    val remounted = new ManualOwner
    try {
      val latest = reporter.report.observe(using remounted)
      assertEquals(latest.now().grading.correct, 0)
      assertEquals(latest.now().grading.status, GradingSummary.Status.Assessed(GradingSummary.Level.Incorrect))
    } finally remounted.killSubscriptions()
  }

  test("workbook replacement isolates old results with identical IDs and returning is fresh") {
    val oldElement = exercise("same-id")
    val newElement = exercise("same-id")
    val oldWorkbook = workbook(Seq(oldElement))
    val newWorkbook = workbook(Seq(newElement))
    val full = info(oldWorkbook)
    val oldReporter = full.reporters.reportersFor(oldElement)
    val owner = new ManualOwner
    try {
      val active = full.reporters.all.flatMapSwitch(entries =>
        if entries.isEmpty then Val(Option.empty[InteractionReport[?]]) else entries.values.head.grading.report.map(Some(_))).observe(using owner)
      full.state.switchWorkbook(Some(newWorkbook))
      assert(!(full.reporters.reportersFor(newElement) eq oldReporter))
      intercept[IllegalArgumentException](full.reporters.reportersFor(oldElement))
      complete(full, oldElement, GradingFixtures.assessed(Verdict.Correct, _), 1)
      assertEquals(active.now().get.grading.correct, 0, "a closed workbook's interaction has no answers on the page")
      complete(full, newElement, GradingFixtures.assessed(Verdict.Incorrect, _), 2)
      assertEquals(active.now().get.grading.status, GradingSummary.Status.Assessed(GradingSummary.Level.Incorrect))
      full.state.switchWorkbook(Some(oldWorkbook))
      assertEquals(active.now().get.grading.correct, 0, "reopening starts from the stored answers")
      assert(!(full.reporters.reportersFor(oldElement) eq oldReporter))
      complete(full, newElement, GradingFixtures.assessed(Verdict.Correct, _), 3)
      assertEquals(active.now().get.grading.correct, 0)
      full.state.switchWorkbook(None)
      assert(full.reporters.all.now().isEmpty)
      assert(active.now().isEmpty)
    } finally owner.killSubscriptions()
  }

  test("selection inside an Airstream observer updates the registry before dependent views render") {
    val original = exercise("same-selection-id")
    val replacement = exercise("same-selection-id")
    val full = info(workbook(Seq(original)))
    val target = workbook(Seq(replacement))
    val owner = new ManualOwner
    try {
      val selected = Var(Option.empty[AllWorkbookInfo])
      selected.signal.changes.foreach(full.workbookNavigationControl.changeWorkbook)(using owner)
      val rendered = full.signals.workbook.combineWith(full.reporters.all).map { (loaded, _) =>
        loaded.toSeq.flatMap(_.loadedWorkbook.allContainedInteractionsById.values).map(full.reporters.reportersFor)
      }.observe(using owner)
      selected.set(Some(target))
      assert(rendered.now().head.interaction eq replacement)
      assert(full.reporters.reportersFor(replacement) eq rendered.now().head)
    } finally owner.killSubscriptions()
  }

  test("current-answer hints are shared and late old-answer hints stay hidden") {
    val element = exercise("hints")
    val full = info(workbook(Seq(element)))
    val reporter = full.reporters.reportersFor(element).grading
    val owner = new ManualOwner
    try {
      val report = reporter.scaffolding.observe(using owner)

      def hint(text: String, offset: Long): Unit = full.interactions.updateHistory(element)(
        HintHistories.shown(_, "", LanguageMap.universalMap[HumanLanguage](text), element.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, at.plusSeconds(offset)))

      full.interactions.updateHistory(element)(HintHistories.requested(_, "", element.scaffoldingElements.head.reference, FeedbackEntity.TestEntity, at.plusSeconds(1)))
      assertEquals(report.now().status, ScaffoldingReport.Status.Pending)
      assert(report.now().feedback.isEmpty)
      hint("hint", 2)
      assertEquals(report.now().status, ScaffoldingReport.Status.Ready)
      full.interactions.updateHistory(element)(_.addState(InteractionState("new", UpdateImportance.MAJOR, at.plusSeconds(3))))
      hint("late", 4)
      assertEquals(report.now().status, ScaffoldingReport.Status.NotRequested)
      assert(report.now().feedback.isEmpty)
    } finally owner.killSubscriptions()
  }

  test("check is offered only for a changed answer without a result, and a retry after a failed run") {
    val element = exercise("requestable")
    val full = info(workbook(Seq(element)))
    val owner = new ManualOwner
    try {
      val report = full.reporters.reportersFor(element).grading.report.observe(using owner)

      def answer(text: String, offset: Long): Unit = full.interactions.updateHistory(element)(_.addState(InteractionState(text, UpdateImportance.MAJOR, at.plusSeconds(offset))))

      assertEquals(report.now().gradingAction, GradingAction.Unavailable, "the starting answer")
      answer("first", 1)
      assertEquals(report.now().gradingAction, GradingAction.Check)
      complete(full, element, GradingFixtures.assessed(Verdict.Incorrect, _), 3)
      assert(report.now().gradingAction.isInstanceOf[GradingAction.Checked], "a result for the current answer")
      answer("second", 4)
      assertEquals(report.now().gradingAction, GradingAction.Check)
      complete(full, element, GradingFixtures.failed("failure", _), 5)
      assertEquals(report.now().gradingAction, GradingAction.RetryErrors, "a failed run may be retried")
    } finally owner.killSubscriptions()
  }

  test("sync classification ignores obsolete confirmations and shares its snapshot") {
    import SyncReporter.Status
    assertEquals(SyncReporter.summarize(InteractionSyncReport(Set.empty[String], Set("obsolete"))).status, Status.Disabled)
    assertEquals(SyncReporter.summarize(InteractionSyncReport(Set("a", "b"), Set.empty[String])).status, Status.Unsynced)
    assertEquals(SyncReporter.summarize(InteractionSyncReport(Set("a", "b"), Set("a", "obsolete"))).status, Status.Partial)
    assertEquals(SyncReporter.summarize(InteractionSyncReport(Set("a", "b"), Set("a", "b"))).status, Status.Synced)
    val owner = new ManualOwner
    try {
      val source = Var(InteractionSyncReport(Set.empty[SyncInformationWithContext], Set.empty))
      val reporter = new SyncReporter(source.signal)
      val first = reporter.report.observe(using owner)
      val second = reporter.report.observe(using owner)
      assert(first.now() eq second.now())
      assertEquals(first.now().status, Status.Disabled)
    } finally owner.killSubscriptions()
  }
}
