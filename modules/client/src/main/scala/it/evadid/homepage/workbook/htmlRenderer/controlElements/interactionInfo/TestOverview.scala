package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.reports.{GradingSummary, GradingTexts}

/** Every visible test of `interaction` as a dot in its tone, the required ones left and the optional ones right; a
  * ring marks a test with visualisations. The Test tab ([[TestPanel]]) shows it on the current answer and lets a click
  * `choose` the test shown (the selection bar marks it), the class overview shows it on a learner's answer.
  */
object TestOverview {
  /** The tests the overview shows of `summary`: required before optional; within each, tests with visualisations
    * (the shape comparison) first.
    */
  def shown(interaction: WorkbookInteractionElement[? <: InteractionFormat], summary: GradingSummary): Seq[GradingSummary.Entry] =
    summary.entries.filterNot(_.hidden).sortBy(entry => (entry.optional, interaction.testViews(entry.grader).visualisations.isEmpty))

  /** The test `entry`'s title as core names it ([[GradingTexts.title]]) in `grading`, in the current language. */
  def testTitle(fullInfo: FullInfo, grading: Signal[GradingSummary], entry: GradingSummary.Entry): Signal[String] =
    grading.map(summary => GradingTexts.title(summary, entry)).flatMapSwitch(fullInfo.signals.messageSignal)

  /** The tests chosen from: the key of the test shown and how another is chosen. */
  final case class Choice(current: Signal[Option[String]], choose: String => Unit)

  def apply(fullInfo: FullInfo, interaction: WorkbookInteractionElement[? <: InteractionFormat], grading: Signal[GradingSummary],
      choice: Option[Choice], modifiers: Modifier[HtmlElement]*): Element = {
    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

    def dot(entry: GradingSummary.Entry): Element = {
      val name = testTitle(fullInfo, grading, entry)
      val look = Seq(cls := s"test-overview__dot feedback-status--${entry.tone.css}",
        cls("test-overview__dot--views") := interaction.testViews(entry.grader).visualisations.nonEmpty,
        title <-- name.combineWith(label(entry.statusLabel)).map((test, status) => s"$test: $status"), aria.label <-- name)
      choice.fold(span(role := "img", look))(chosen => button(typ := "button", look,
        aria.pressed <-- chosen.current.map(_.contains(entry.grader.key).toString),
        onClick --> (_ => chosen.choose(entry.grader.key))))
    }

    def column(name: LanguageMapContentId, optional: Boolean): Element = {
      val entries = grading.map(shown(interaction, _).filter(_.optional == optional))
      div(cls := "test-overview__column",
        span(cls := "test-overview__name", child.text <-- label(name)),
        div(cls := "test-overview__dots", children <-- entries.map(_.map(dot)),
          child.maybe <-- entries.map(_.isEmpty).distinct.map(Option.when(_)(
            span(cls := "interaction-drawer__note", child.text <-- label(WorkbookLabel.InteractionRow("NoTests")))))))
    }

    div(FeedbackPanels.tone(grading.map(_.tone), "element-card test-overview"), role := "group",
      aria.label <-- label(WorkbookLabel.InteractionRow("Test")), modifiers,
      column(WorkbookLabel.InteractionRow("Required"), optional = false),
      column(WorkbookLabel.InteractionRow("Optional"), optional = true))
  }
}
