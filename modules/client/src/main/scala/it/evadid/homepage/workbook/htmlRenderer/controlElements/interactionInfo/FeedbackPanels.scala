package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.workbook.htmlRenderer.InlineMarkdown
import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{ButtonState, Collapsible, HoverBox, HtmlButtonElement, UiIcon}
import com.raquo.laminar.codecs.{BooleanAsIsCodec, StringAsIsCodec}
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.InteractionFormat
import it.evadid.workbook.reports.{GradingAction, GradingSummary, ScaffoldingReport}
import it.evadid.core.util.time.InfoUtil
import java.time.Instant
import java.util.UUID

/**
  * Grading and hint presentation of the fullscreen editor sidebar, and the parts an interaction's rows share with it
  * ([[TestRow]]: the check request, the result button and the result list). All render from one
  * [[InteractionFeedbackView]] (and thus one `GradingReporter`).
  */
object FeedbackPanels {

  /** The sidebar's hint part: the request, the hint's state and the hint itself; `None` without a scaffolder. */
  private[interactionInfo] def sidebarHints[F <: InteractionFormat](view: InteractionFeedbackView[F]): Option[Seq[Element]] =
    Option.when(view.scaffoldingSupported)(Seq(
      div(cls := barCss, div(cls := "feedback-actions", hintButton(view)),
        div(cls := "feedback-status-line", role := "status", aria.live := "polite", hintChip(view),
          sourceBadge(view))),
      p(tone(view.scaffolding.map(_.status.tone), "feedback-text feedback-hint-text interaction-hint-panel"),
        hidden <-- showsSteps(view), child.text <-- view.scaffoldingText),
      hintSteps(view, "interaction-hint-panel")))

  /** The sidebar's check bar: the request and the overall result; `None` without graders. */
  private[interactionInfo] def sidebarCheckBar[F <: InteractionFormat](view: InteractionFeedbackView[F]): Option[Element] =
    Option.when(view.gradingSupported)(
      div(cls := barCss, div(cls := "feedback-actions", gradingButton(view, view.label(WorkbookLabel.FeedbackPanel("GradingRequest")))),
        div(cls := "feedback-status-line", role := "status", aria.live := "polite", scoreChip(view), groupChips(view))))

  /** The sidebar's checks, each with its result; `None` without graders. */
  private[interactionInfo] def sidebarChecks[F <: InteractionFormat](view: InteractionFeedbackView[F]): Option[Element] =
    Option.when(view.gradingSupported)(gradingEntries(view))

  /** The checks passed of all, e.g. "3/5 correct". */
  private def compactScore[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] =
    view.grading.combineWith(view.label(WorkbookLabel.FeedbackPanel("CompactScore"))).map { (state, template) =>
      template.filledIn(Seq(state.correct.toString, state.total.toString))
    }

  private val barCss = "interaction-feedback feedback-bar grading-info-line"

  /** Where the shown hint comes from: a badge for a hint the LLM wrote, another for a fixed fallback text. */
  private def sourceBadge[F <: InteractionFormat](view: InteractionFeedbackView[F]): Modifier[HtmlElement] =
    child.maybe <-- view.scaffolding.map(report => (report.isAiHint, report.isFallbackHint)).distinct.map {
      case (true, _) => Some(span(cls := "ai-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("AiBadge"))))
      case (_, true) => Some(span(cls := "fallback-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("FallbackBadge"))))
      case _ => None
    }

  private[interactionInfo] def tone(tone: Signal[Tone], base: String): Modifier[HtmlElement] =
    cls <-- tone.map(value => s"$base feedback-status--${value.css}")

  private def toneIcon(value: Signal[Tone]): Element =
    span(cls := "feedback-icon-slot", child <-- value.distinct.map(t => createFeedbackIcon(t.icon)))

  /** The check request named `label`, enabled while a check can be asked for ([[GradingAction.requestable]]). While
    * grading runs, the button shows the pending spinner in place of its icon, so a click is answered at once.
    */
  private[interactionInfo] def gradingButton[F <: InteractionFormat](view: InteractionFeedbackView[F], label: Signal[String]): Element = {
    val state = view.gradingAction.map(action =>
      ButtonState(Some(UiIcon.FeedbackCheck), enabled = action.requestable, loading = action == GradingAction.Running))
    HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => view.requestGrading(),
      cls := "feedback-action feedback-action--primary", title <-- label,
      span(cls := "feedback-button-label", child.text <-- label)).getDomElement()
  }

  /** The hint request, named by the hint's state. */
  private def hintButton[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element = {
    val status = view.scaffolding.map(_.status).distinct
    // A stepwise scaffolder asks for its next hint once it gave one, and for none once it gave all.
    val action = status.combineWith(view.shownSteps.map(_.nonEmpty), view.moreHints).map {
      case (ScaffoldingReport.Status.Pending, _, _) => WorkbookLabel.ScaffoldingStatus("Loading")
      case (_, _, false) => WorkbookLabel.FeedbackPanel("AllHintsShown")
      case (ScaffoldingReport.Status.Error, _, _) => WorkbookLabel.FeedbackPanel("ScaffoldingRetry")
      case (_, true, _) => WorkbookLabel.FeedbackPanel("NextHint")
      case _ => WorkbookLabel.FeedbackPanel("ScaffoldingRequest")
    }
    val stateText = LabelSelection(action, Seq(WorkbookLabel.ScaffoldingStatus("Loading"), WorkbookLabel.FeedbackPanel("AllHintsShown"),
      WorkbookLabel.FeedbackPanel("ScaffoldingRetry"), WorkbookLabel.FeedbackPanel("NextHint"), WorkbookLabel.FeedbackPanel("ScaffoldingRequest")), view.label)(Some(_))
    val state = status.combineWith(view.moreHints).map((current, more) => ButtonState(
      Some(if current == ScaffoldingReport.Status.Error then UiIcon.FeedbackError else UiIcon.FeedbackHint),
      enabled = more, loading = current == ScaffoldingReport.Status.Pending))
    HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => view.requestScaffolding(),
      tone(status.map(_.tone), "feedback-action scaffolding-info"),
      title <-- view.scaffoldingText,
      span(cls := "feedback-button-label", aria.live := "polite", child.text <-- stateText),
      dataAttr("tooltip") <-- view.scaffoldingText).getDomElement()
  }

  /** The overall grading result with its progress. */
  private def scoreChip[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element = {
    val scoreText = compactScore(view)
    span(tone(view.grading.map(_.tone), "feedback-chip feedback-score-chip"),
      title <-- scoreText, aria.label <-- scoreText,
      toneIcon(view.grading.map(_.tone)),
      span(cls := "feedback-chip__text", child.text <-- view.grading.combineWith(view.label(WorkbookLabel.GradingStatus("NotRun"))).map { (state, notRun) =>
        if state.notRequested == state.total then notRun else s"${state.correct}/${state.total}"
      }),
      progressTag(cls := "feedback-progress", aria.hidden := true,
        maxAttr <-- view.grading.map(_.total.max(1).toString), value <-- view.grading.map(_.correct.toString)))
  }

  /** The hint's state. */
  private def hintChip[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element = {
    val hintStatus = hintStatusText(view)
      .combineWith(view.label(WorkbookLabel.ScaffoldingStatus("Label"))).map((status, label) => s"$label: $status")
    span(tone(view.scaffolding.map(_.status.tone), "feedback-chip feedback-hint-chip"),
      title <-- hintStatus, aria.label <-- hintStatus,
      createFeedbackIcon(UiIcon.FeedbackHint),
      span(cls := "feedback-chip__text", child.text <-- hintStatusText(view)))
  }

  /** The label of the hint's status, e.g. "pending". */
  private def hintStatusText[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] =
    LabelSelection(view.scaffolding, ScaffoldingReport.Status.values.map(_.label), view.label)(result => Some(view.scaffoldingLabel(result)))

  /** Counts per nonempty result tone, shown in the header so a collapsed section stays informative. */
  private def groupChips[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element =
    span(cls := "feedback-group-chips", children <-- view.grading.map { state =>
      state.toneCounts.toList.map { (resultTone, count) =>
        val text = view.label(resultTone.label).map(label => s"$label: $count")
        span(cls := s"feedback-chip feedback-chip--compact feedback-status--${resultTone.css}",
          title <-- text, aria.label <-- text,
          createFeedbackIcon(resultTone.icon), span(cls := "feedback-chip__text", count.toString))
      }
    })

  private def entryRow[F <: InteractionFormat](view: InteractionFeedbackView[F], entry: GradingSummary.Entry): Element =
    FeedbackEntryRow(if entry.hidden then UiIcon.FeedbackHidden else entry.tone.icon, entry.tone, view.title(entry),
      view.label(entry.statusLabel), entry.result.filter(_ => entry.executed && !entry.hidden).flatMap(_.time), view.feedback(entry))

  /** Every check of `part` of the grading (all of it, or its required or optional checks) with its result. */
  private[interactionInfo] def gradingEntries[F <: InteractionFormat](view: InteractionFeedbackView[F],
      part: GradingSummary => GradingSummary = identity): Element =
    ul(cls := "feedback-entries feedback-section-content", children <-- view.grading.map(summary => part(summary).entries.map(entryRow(view, _))))

  /** Whether the hints a stepwise scaffolder gave replace the single hint's text. */
  private def showsSteps[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[Boolean] =
    view.shownSteps.map(_.nonEmpty).distinct

  /** The hints a stepwise scaffolder gave the task, numbered in order; hidden while there is none. */
  private def hintSteps[F <: InteractionFormat](view: InteractionFeedbackView[F], css: String): Element =
    ol(cls := s"feedback-hint-steps $css", hidden <-- showsSteps(view).map(!_),
      children <-- view.shownSteps.map(_.map(step => li(cls := "feedback-text feedback-hint-text feedback-hint-step", stepContent(step)))))

  /** A hint step as its author wrote it: Markdown inline, any other text as it is. */
  private def stepContent(content: LanguageMapContent): Element = content match {
    case LanguageMapContent.Text(text, LanguageMapContent.TextFormat.Markdown) => InlineMarkdown.element(Val(text))
    case other => span(other.asString)
  }
}
