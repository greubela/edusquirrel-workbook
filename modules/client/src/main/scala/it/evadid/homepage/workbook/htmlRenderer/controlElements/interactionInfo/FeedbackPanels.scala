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
import it.evadid.workbook.reports.{GradingSummary, ScaffoldingReport}
import it.evadid.core.util.time.InfoUtil
import java.time.Instant
import java.util.UUID

/**
  * Grading and hint presentation shared by the workbook overview and the fullscreen editor sidebar.
  * Both placements render the same parts from one [[InteractionFeedbackView]] (and thus one
  * `GradingReporter`); they differ only in how the results are disclosed and when the hint card shows.
  */
object FeedbackPanels {
  enum Placement(val css: String) {
    /** Below an exercise: only the request buttons show until the reader expands the results; hint card once a hint exists. */
    case Overview extends Placement("overview")
    /** Beside the fullscreen editor: results expanded, hint card always present. */
    case Sidebar extends Placement("sidebar")
  }

  private val openProp = htmlProp("open", BooleanAsIsCodec)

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
      div(cls := barCss, div(cls := "feedback-actions", gradingButton(view)),
        div(cls := "feedback-status-line", role := "status", aria.live := "polite", scoreChip(view), groupChips(view))))

  /** The sidebar's checks, each with its result; `None` without graders. */
  private[interactionInfo] def sidebarChecks[F <: InteractionFormat](view: InteractionFeedbackView[F]): Option[Element] =
    Option.when(view.gradingSupported)(gradingEntries(view))

  /** A line's own hint and check controls (a programming exercise's bar below its preview), for an interaction with a
    * scaffolder or graders. Each is a request button until its answer is there for the current answer; then it turns
    * into that answer in short (the hint; the checks passed, one dot per check), which shows the answer while hovered
    * or focused and opens the editor (`open`), whose side panel shows it in full, when clicked. Changing the answer
    * turns it back into the request.
    */
  private[interactionInfo] def barControls[F <: InteractionFormat](view: InteractionFeedbackView[F], open: () => Unit): Seq[Element] =
    Option.when(view.scaffoldingSupported)(barHint(view, open)).toSeq ++
      Option.when(view.gradingSupported)(barCheck(view, open)).toSeq

  private def barHint[F <: InteractionFormat](view: InteractionFeedbackView[F], open: () => Unit): Element =
    // A stepwise scaffolder keeps the request until it gave all its hints.
    val answered = view.scaffolding.map(report => report.status == ScaffoldingReport.Status.Ready && !(report.steps.nonEmpty && report.more)).distinct
    val caption = view.label(WorkbookLabel.FeedbackPanel("HintShort")).combineWith(view.label(WorkbookLabel.FeedbackPanel("NextHintShort")),
      view.shownSteps.map(_.nonEmpty)).map((first, next, shown) => if shown then next else first)
    div(cls := "feedback-bar-control", child <-- answered.map {
      case false => hintButton(view, caption)
      case true => button(typ := "button", cls := "feedback-action feedback-bar-result feedback-status--neutral",
        aria.label <-- view.label(WorkbookLabel.FeedbackPanel("ScaffoldingTitle")),
        createFeedbackIcon(UiIcon.FeedbackHint),
        span(cls := "feedback-button-label", child.text <-- view.label(WorkbookLabel.FeedbackPanel("HintShort"))),
        HoverBox(s"hint-${UUID.randomUUID()}", div(cls := "hover-box--neutral feedback-bar-box",
          p(cls := "feedback-text feedback-hint-text", child.text <-- view.hintText),
          p(cls := "feedback-bar-box__more", child.text <-- view.label(WorkbookLabel.FeedbackPanel("OpenDetails")))),
          placement = HoverBox.Placement.Above),
        onClick --> (_ => open()))
    })

  private def barCheck[F <: InteractionFormat](view: InteractionFeedbackView[F], open: () => Unit): Element =
    div(cls := "feedback-bar-control", child <-- view.grading.map(summary => summary.entries.exists(_.executed) && !summary.pending).distinct.map {
      case false => gradingButton(view)
      case true =>
        val score = compactScore(view)
        button(typ := "button", tone(view.grading.map(_.tone), "feedback-action feedback-bar-result"),
          aria.label <-- score,
          span(cls := "feedback-bar-result__dots", aria.hidden := true, children <-- view.grading.map(_.entries.map(entry =>
            span(cls := s"feedback-bar-result__dot feedback-status--${entry.tone.css}")))),
          span(cls := "feedback-button-label", child.text <-- score),
          HoverBox(s"checks-${UUID.randomUUID()}", div(cls := "hover-box--neutral feedback-bar-box",
            p(cls := "feedback-bar-box__title", child.text <-- score),
            gradingEntries(view),
            p(cls := "feedback-bar-box__more", child.text <-- view.label(WorkbookLabel.FeedbackPanel("OpenDetails")))),
            placement = HoverBox.Placement.Above),
          onClick --> (_ => open()))
    })

  /** What the workbook rail's check icon shows while hovered, for every graded interaction once a check has run on the
    * current answer: the result and the checks not passed, each with its feedback.
    */
  private[interactionInfo] def railSummary[F <: InteractionFormat](view: InteractionFeedbackView[F]): HtmlElement =
    div(cls := "hover-box--neutral feedback-bar-box",
      p(cls := "feedback-bar-box__title", child.text <-- compactScore(view)),
      ul(cls := "feedback-entries feedback-section-content",
        children <-- view.grading.map(_.entries.filter(entry => entry.executed && entry.tone != Tone.Correct).map(entryRow(view, _)))),
      p(cls := "feedback-bar-box__more", child.text <-- view.grading.combineWith(view.label(WorkbookLabel.FeedbackPanel("PassedCount")))
        .map((state, template) => if state.correct == 0 then "" else template.filledIn(Seq(state.correct.toString)))))

  /** The checks passed of all, e.g. "3/5 correct". */
  private def compactScore[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] =
    view.grading.combineWith(view.label(WorkbookLabel.FeedbackPanel("CompactScore"))).map { (state, template) =>
      template.filledIn(Seq(state.correct.toString, state.total.toString))
    }

  /** Action bar, grading results and hint card for one interaction. */
  private[interactionInfo] def panel[F <: InteractionFormat](view: InteractionFeedbackView[F], placement: Placement): Seq[Element] =
    if placement == Placement.Overview && view.gradingSupported then collapsedOverview(view)
    else Seq(div(cls := barCss, actions(view, None), statusLine(view))) ++ gradingCard(view, placement).toSeq ++ hintCard(view, placement).toSeq

  private val barCss = "interaction-feedback feedback-bar grading-info-line"

  /** Where the shown hint comes from: a badge for a hint the LLM wrote, another for a fixed fallback text. */
  private def sourceBadge[F <: InteractionFormat](view: InteractionFeedbackView[F]): Modifier[HtmlElement] =
    child.maybe <-- view.scaffolding.map(report => (report.isAiHint, report.isFallbackHint)).distinct.map {
      case (true, _) => Some(span(cls := "ai-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("AiBadge"))))
      case (_, true) => Some(span(cls := "fallback-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("FallbackBadge"))))
      case _ => None
    }

  /**
    * Overview of a graded exercise: the status line and results stay hidden until the reader opens them with the
    * details toggle, asks for a grading with Check or a new verdict arrives (graded after the panel was shown, e.g. by a
    * grader that judges every change); verdicts recorded earlier, such as those of a restored answer, do not open them.
    */
  private def collapsedOverview[F <: InteractionFormat](view: InteractionFeedbackView[F]): Seq[Element] = {
    val details = Collapsible(initiallyExpanded = false)
    val toggle = details.toggle(cls := "feedback-action feedback-details-toggle",
      span(cls := "feedback-button-label", child.text <-- LabelSelection(details.expanded,
        Seq(WorkbookLabel.FeedbackPanel("DetailsHide"), WorkbookLabel.FeedbackPanel("DetailsShow")), view.label)(open => Some(if open then WorkbookLabel.FeedbackPanel("DetailsHide") else WorkbookLabel.FeedbackPanel("DetailsShow")))))
    val shownSince = Instant.now()
    val newVerdicts = view.grading.map(_.entries.filter(_.executed).flatMap(_.result).flatMap(_.time).maxOption).distinct.changes.filter(_.exists(_.isAfter(shownSince)))
    Seq(div(cls := barCss, actions(view, Some(toggle), () => details.set(true)), newVerdicts --> (_ => details.set(true))),
      details.body(cls := "feedback-details", statusLine(view), gradingCard(view, Placement.Overview))) ++
      hintCard(view, Placement.Overview).toSeq
  }

  private def tone(tone: Signal[Tone], base: String): Modifier[HtmlElement] =
    cls <-- tone.map(value => s"$base feedback-status--${value.css}")

  private def toneIcon(value: Signal[Tone]): Element =
    span(cls := "feedback-icon-slot", child <-- value.distinct.map(t => createFeedbackIcon(t.icon)))

  /** Request buttons, optionally followed by the overview's details toggle; `onGrading` runs when Check is clicked. */
  private def actions[F <: InteractionFormat](view: InteractionFeedbackView[F], toggle: Option[Element],
      onGrading: () => Unit = () => ()): Element =
    div(cls := "feedback-actions",
      Option.when(view.gradingSupported)(gradingButton(view, onGrading)),
      Option.when(view.scaffoldingSupported)(hintButton(view)),
      toggle)

  /** While grading runs, the button shows the pending spinner in place of its icon, so a click is answered at once. */
  private def gradingButton[F <: InteractionFormat](view: InteractionFeedbackView[F], onGrading: () => Unit = () => ()): Element = {
    val state = view.grading.map(_.pending).combineWith(view.gradingRequestable).map((pending, requestable) =>
      ButtonState(Some(UiIcon.FeedbackCheck), enabled = requestable, loading = pending))
    HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => {
      onGrading();
      view.requestGrading()
    },
      cls := "feedback-action feedback-action--primary",
      title <-- view.label(WorkbookLabel.FeedbackPanel("GradingRequest")),
      span(cls := "feedback-button-label", child.text <-- view.label(WorkbookLabel.FeedbackPanel("GradingRequest")))).getDomElement()
  }

  /** The hint request; `caption`, where given, names it instead of its state (a line's bar has room for a word). */
  private def hintButton[F <: InteractionFormat](view: InteractionFeedbackView[F], caption: Signal[String] = Signal.fromValue("")): Element = {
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
    val actionText = caption.combineWith(stateText).map((short, full) => if short.isEmpty then full else short)
    val state = status.combineWith(view.moreHints).map((current, more) => ButtonState(
      Some(if current == ScaffoldingReport.Status.Error then UiIcon.FeedbackError else UiIcon.FeedbackHint),
      enabled = more, loading = current == ScaffoldingReport.Status.Pending))
    HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => view.requestScaffolding(),
      tone(status.map(_.tone), "feedback-action scaffolding-info"),
      title <-- view.scaffoldingText,
      span(cls := "feedback-button-label", aria.live := "polite", child.text <-- actionText),
      dataAttr("tooltip") <-- view.scaffoldingText).getDomElement()
  }

  /** Overall result with progress, and the hint state. */
  private def statusLine[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element = {
    val canGrade = view.gradingSupported
    val canHint = view.scaffoldingSupported
    div(cls := "feedback-status-line", role := "status", aria.live := "polite",
      Option.when(canGrade)(scoreChip(view)),
      Option.when(canGrade)(unavailableChip(view)),
      Option.when(canHint)(hintChip(view)))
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

  /** How many checks could not run. Not beside [[groupChips]], which count those among their tones already: each check
    * is counted once.
    */
  private def unavailableChip[F <: InteractionFormat](view: InteractionFeedbackView[F]): Modifier[HtmlElement] =
    child.maybe <-- view.grading.combineWith(view.label(WorkbookLabel.FeedbackPanel("CompactUnavailable"))).map { (state, template) =>
      Option.when(state.unavailable > 0 && state.unavailable < state.total) {
        val text = template.filledIn(Seq(state.unavailable.toString))
        span(cls := "feedback-chip feedback-status--neutral", title := text, aria.label := text,
          createFeedbackIcon(UiIcon.FeedbackNotRun), span(cls := "feedback-chip__text", state.unavailable.toString))
      }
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

  private def entryRow[F <: InteractionFormat](view: InteractionFeedbackView[F], entry: GradingSummary.Entry): Element = {
    val time = entry.result.filter(_ => entry.executed && !entry.hidden).flatMap(_.time)
    li(cls := s"feedback-entry feedback-status--${entry.tone.css}",
      span(cls := "feedback-entry__icon", createFeedbackIcon(if entry.hidden then UiIcon.FeedbackHidden else entry.tone.icon)),
      div(cls := "feedback-entry__body",
        div(cls := "feedback-entry__heading",
          span(cls := "feedback-test-description", child.text <-- view.title(entry)),
          span(cls := "feedback-entry__meta",
            span(cls := "feedback-entry__status", child.text <-- view.label(entry.statusLabel)),
            time.map(at => timeTag(cls := "feedback-date", htmlAttr("datetime", StringAsIsCodec) := at.toString,
              title := InfoUtil.datetimeFormattedInFull(at), InfoUtil.datetimeFormattedForHumans(at))))),
        view.feedback(entry).map(text => p(cls := "feedback-text", child.text <-- text))))
  }

  private def gradingEntries[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element =
    ul(cls := "feedback-entries feedback-section-content", children <-- view.grading.map(_.entries.map(entryRow(view, _))))

  /** Expanded in the sidebar; in the overview a plain section, as the details toggle already discloses it. */
  private def gradingCard[F <: InteractionFormat](view: InteractionFeedbackView[F], placement: Placement): Option[Element] =
    Option.when(view.gradingSupported) {
      val sectionCss = s"feedback-section feedback-grading feedback-section--${placement.css}"
      val header = Seq(
        span(cls := "feedback-summary__icon", createFeedbackIcon(UiIcon.FeedbackGrading)),
        h3(cls := "feedback-summary__title", child.text <-- view.label(WorkbookLabel.FeedbackPanel("GradingTitle"))),
        groupChips(view))
      val entries = gradingEntries(view)
      placement match {
        case Placement.Sidebar => detailsTag(cls := sectionCss, openProp := true, summaryTag(cls := "feedback-summary", header), entries)
        case Placement.Overview => sectionTag(cls := sectionCss, div(cls := "feedback-summary feedback-summary--static", header), entries)
      }
    }

  /**
    * In the overview the card appears only for a completed hint on the current answer; in the
    * sidebar it always explains the hint state. It opens automatically whenever content arrives. A stepwise
    * scaffolder's card lists the hints it gave the task, shown once it gave one.
    */
  private def hintCard[F <: InteractionFormat](view: InteractionFeedbackView[F], placement: Placement): Option[Element] =
    Option.when(view.scaffoldingSupported) {
      val ready = view.scaffolding.map(report => report.steps.fold(report.status == ScaffoldingReport.Status.Ready)(_.shown.nonEmpty)).distinct
      val requested = view.scaffolding.map(_.status != ScaffoldingReport.Status.NotRequested).distinct
      detailsTag(tone(view.scaffolding.map(_.status.tone), s"feedback-section interaction-hint-panel feedback-section--${placement.css}"),
        if placement == Placement.Overview then hidden <-- ready.map(!_) else emptyMod,
        openProp <-- (if placement == Placement.Overview then ready else requested),
        summaryTag(cls := "feedback-summary",
          span(cls := "feedback-summary__icon", createFeedbackIcon(UiIcon.FeedbackHint)),
          h3(cls := "feedback-summary__title", child.text <-- view.label(WorkbookLabel.FeedbackPanel("ScaffoldingTitle"))),
          sourceBadge(view),
          span(tone(view.scaffolding.map(_.status.tone), "feedback-chip feedback-chip--compact"),
            toneIcon(view.scaffolding.map(_.status.tone)),
            span(cls := "feedback-chip__text", child.text <-- hintStatusText(view)))),
        p(cls := "feedback-text feedback-section-content feedback-hint-text", hidden <-- showsSteps(view),
          child.text <-- (if placement == Placement.Overview then view.hintText else view.scaffoldingText)),
        hintSteps(view, "feedback-section-content"))
    }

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
