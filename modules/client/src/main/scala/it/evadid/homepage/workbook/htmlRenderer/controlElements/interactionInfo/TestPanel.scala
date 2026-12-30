package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.webElements.basic.Stepper
import it.evadid.homepage.workbook.htmlRenderer.atomarLineRenderings.ElementCard
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookLabel}
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.vm.execution.ProgramEntry
import it.evadid.workbook.reports.GradingSummary

/** The Test tab beside an editor ([[InteractionRows.side]]): the [[TestRow]] at full height.
  *
  * On top the [[TestOverview]], whose selection bar marks the test shown below and where a click shows another. Below it the
  * check request while one can be asked for; when the tests last ran is the overview's tooltip. Then the test shown,
  * stepped through with a [[Stepper]]: its title and result, then cards for its feedback, its visualisations, where
  * it runs the program, the
  * outputs of its run ([[it.evadid.workbook.elements.TestViews]], drawn by `render`, and the error its result reports),
  * each stepped through where there are several; empty cards are left out.
  */
private[interactionInfo] object TestPanel {
  def apply[F <: InteractionFormat](view: InteractionFeedbackView[F], render: DerivedContent => Element): Element = {
    def views(grader: WorkbookInteractionGrader[?, ?]) = view.interaction.testViews(grader)

    val shown: Signal[Seq[GradingSummary.Entry]] = view.grading.map(TestOverview.shown(view.interaction, _))
    val chosen = Var(Option.empty[String])
    val current: Signal[Option[GradingSummary.Entry]] = shown.combineWith(chosen.signal).map((entries, key) =>
      key.flatMap(at => entries.find(_.grader.key == at)).orElse(entries.headOption))
    val currentKey = current.map(_.map(_.grader.key)).distinct
    val place = shown.combineWith(currentKey).map((entries, key) => key.fold(0)(at => entries.indexWhere(_.grader.key == at).max(0)))
    val stepTo = new EventBus[Int]
    val labels = Stepper.Labels(view.label(WorkbookLabel.InteractionRow("Previous")), view.label(WorkbookLabel.InteractionRow("Next")))

    val overview = TestOverview(view.fullInfo, view.interaction, view.grading, Some(TestOverview.Choice(currentKey, key => chosen.set(Some(key)))),
      title <-- TestRow.checkedAt(view))

    def card(name: LanguageMapContentId, content: Element): Element =
      ElementCard(view.fullInfo, WorkbookContent(name), content, collapsible = true).getDomElement()

    /** A card stepping through `contents`, drawn by `render`; none without contents. */
    def stepped(name: LanguageMapContentId, contents: Seq[DerivedContent]): Option[Element] = Option.when(contents.nonEmpty) {
      val at = Var(0)
      card(name, div(cls := "test-panel__stepped",
        Stepper(Val(contents.size), at.signal, at.set,
          at.signal.distinct.flatMapSwitch(index => view.fullInfo.signals.textSignal(contents(index).label)), labels),
        child <-- at.signal.distinct.map(index => render(contents(index)))))
    }

    /** Where the test runs the program: as the test names it ([[it.evadid.workbook.elements.TestViews.entry]]), else as
      * its result reports it.
      */
    def entryOf(testViews: it.evadid.workbook.elements.TestViews, current: GradingSummary.Entry): Option[ProgramEntry] =
      testViews.entry.orElse(current.result.flatMap(_.additionalData).collect {
        case info: AdditionalProgrammingTestInfo => info.testInvocation.map(_.entry)
      }.flatten)

    /** The entry as a card: a call or main method as written, the program's own start by name. */
    def invocation(at: ProgramEntry): Element = card(WorkbookLabel.InteractionRow("Invocation"),
      at.written.fold(p(cls := "feedback-text", child.text <-- view.label(WorkbookLabel.InteractionRow("ProgramStart"))))(written =>
        code(cls := "test-panel__call", written)))

    /** The error the test's run stopped with, as its result reports it. */
    def failure(entry: GradingSummary.Entry): Option[String] = entry.result.flatMap(_.additionalData).collect {
      case info: AdditionalProgrammingTestInfo => info.programFailure
    }.flatten

    /** The test of `first` while it is shown: its result follows the current answer (`entry`), its views stay drawn. */
    def test(first: GradingSummary.Entry, entry: Signal[GradingSummary.Entry]): Element = {
      // A new result (or none) builds the texts anew.
      val result = entry.distinctBy(current => (current.group, current.result.flatMap(_.time)))
      val testViews = views(first.grader)
      div(cls := "test-panel__test",
        div(cls := "test-panel__head",
          Stepper(shown.map(_.size), place, stepTo.emit, view.title(first), labels),
          child <-- result.map(current => div(cls := s"test-panel__status feedback-status--${current.tone.css}", role := "status",
            createFeedbackIcon(current.tone.icon), span(child.text <-- view.label(current.statusLabel)),
            current.result.filter(_ => current.executed).flatMap(_.time).map(at => timeTag(cls := "feedback-date",
              htmlAttr("datetime", StringAsIsCodec) := at.toString, title := InfoUtil.datetimeFormattedInFull(at),
              InfoUtil.datetimeFormattedForHumans(at)))))),
        child.maybe <-- result.map(current => view.feedback(current).map(text =>
          card(WorkbookLabel.InteractionRow("Feedback"), p(cls := "feedback-text", child.text <-- text)))),
        stepped(WorkbookLabel.InteractionRow("Visualisation"), testViews.visualisations),
        child.maybe <-- result.map(entryOf(testViews, _)).distinct.map(_.map(invocation)),
        stepped(WorkbookLabel.InteractionRow("Output"), testViews.outputs),
        child.maybe <-- result.map(failure).distinct.map(_.map(error =>
          card(WorkbookLabel.InteractionRow("Error"), pre(cls := "program-console", span(cls := "program-console__error", error))))))
    }

    div(cls := "test-panel",
      stepTo.events.withCurrentValueOf(shown).map((at, entries) => entries.lift(at).map(_.grader.key)) --> chosen.writer,
      div(cls := "test-panel__overview", overview, div(cls := "test-panel__action", TestRow.action(view, showChecked = false))),
      child.maybe <-- current.distinctBy(_.map(_.grader.key)).map(_.map(first =>
        test(first, current.changes.collect { case Some(entry) if entry.grader.key == first.grader.key => entry }.toSignal(first)))))
  }
}
