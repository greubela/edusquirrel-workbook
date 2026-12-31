package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookLabel}
import it.evadid.workbook.reports.{GradingAction, GradingSummary}
import it.evadid.workbook.session.user.LearnedAction

import java.time.Instant

/** The row of an interaction's checks: its required tests | its optional tests | the check request or when it ran
  * ([[GradingAction]]). Each group of tests shows, once checked, a [[ResultButton]] with a dot per test, whose list
  * shows every test of the group as the editor's side panel does; until then how many tests wait for a check.
  */
private[interactionInfo] object TestRow {
  /** The tests of one column: the required ones (hidden ones included) or the optional ones. */
  private enum Group(val part: GradingSummary => GradingSummary, val score: LanguageMapContentId, val unchecked: LanguageMapContentId,
      val none: LanguageMapContentId) {
    case Required extends Group(_.required, WorkbookLabel.InteractionRow("RequiredScore"), WorkbookLabel.InteractionRow("RequiredUnchecked"),
      WorkbookLabel.InteractionRow("NoRequired"))
    case Optional extends Group(_.optional, WorkbookLabel.InteractionRow("OptionalScore"), WorkbookLabel.InteractionRow("OptionalUnchecked"),
      WorkbookLabel.InteractionRow("NoOptional"))
  }

  def apply[F <: InteractionFormat](view: InteractionFeedbackView[F]): InteractionRow =
    InteractionRow("test", InteractionRow.Entry(view.grading.map(icon), WorkbookLabel.InteractionRow("Test"), tooltip(view),
        byAi(view).map(Option.when(_)(InteractionRow.Badge.Ai))),
      () => InteractionRow.Columns(column(view, Group.Required), column(view, Group.Optional), action(view)),
      InteractionRow.Calls(open = view.reporter.requestedCheckEnded, cue = cue(view)))

  /** Whether the tests together judged the answer correct with an AI taking part ([[Tone.CorrectByAi]]). */
  private def byAi[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[Boolean] =
    view.grading.map(_.tone == Tone.CorrectByAi).distinct

  /** The required tests in short and, where an AI judged the answer correct, that it did, e.g. "1/1 required tests ·
    * Correct per AI": the AI badge itself says nothing to assistive technology.
    */
  private def tooltip[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] =
    summaryText(view, Group.Required).combineWith(byAi(view), view.label(Tone.CorrectByAi.label)).map {
      case (summary, true, ai) => s"$summary · $ai"
      case (summary, false, _) => summary
    }

  /** How long, in ms, a changed answer stays as it is before the Test entry asks to be noticed. */
  val cueDelay = 10000

  /** Whether the Test entry asks to be noticed: the answer changed on this page, then stayed as it is for [[cueDelay]]
    * ms, waits for a check, and the user has never asked for one ([[LearnedAction.Checked]]).
    */
  private def cue[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[Boolean] = {
    val edits = view.reporter.report.map(_.answer).distinct.changes
    val settled = EventStream.merge(edits.mapTo(false), edits.debounce(cueDelay).mapTo(true)).startWith(false)
    settled.combineWith(view.gradingAction, view.fullInfo.signals.learned(LearnedAction.Checked))
      .map((still, action, learned) => still && action == GradingAction.Check && !learned).distinct
  }

  private[interactionInfo] def icon(summary: GradingSummary): UiIcon = {
    import GradingSummary.Level.*
    import GradingSummary.Status.{Assessed, Error, NotRequested, Pending}
    summary.status match {
      case NotRequested => UiIcon.GradingUnrequested
      case Pending => UiIcon.GradingPending
      case Error => UiIcon.GradingError
      case Assessed(Incorrect) => UiIcon.GradingIncorrect
      case Assessed(PartiallyCorrect) => UiIcon.GradingPartial
      case Assessed(Correct | RequiredCorrect) => UiIcon.GradingCorrect
    }
  }

  /** Whether the group's tests were asked to check the current answer: they have a result or are running. */
  private def checked(group: GradingSummary): Boolean = group.entries.exists(entry => entry.executed || entry.group == GradingSummary.Group.Pending)

  /** The group in short, e.g. "1/2 required tests" or "2 required tests · unchecked"; of the required tests of a solved
    * exercise also at which check it was solved.
    */
  private def summaryText[F <: InteractionFormat](view: InteractionFeedbackView[F], group: Group): Signal[String] = {
    val score = view.grading.map(group.part).map(part => (part.total, part.correct, checked(part))).distinct.flatMapSwitch {
      case (0, _, _) => view.label(group.none)
      case (total, _, false) => view.label(group.unchecked).map(_.filledIn(Seq(total.toString)))
      case (total, correct, true) => view.label(group.score).map(_.filledIn(Seq(correct.toString, total.toString)))
    }
    if group == Group.Optional then score
    else score.combineWith(view.solvedAtAttempt, view.label(WorkbookLabel.InteractionRow("SolvedAtAttempt"))).map {
      case (text, Some(attempt), template) => template.filledIn(Seq(text, attempt.toString))
      case (text, None, _) => text
    }
  }

  private def column[F <: InteractionFormat](view: InteractionFeedbackView[F], group: Group): Modifier[HtmlElement] = {
    val part = view.grading.map(group.part)
    child <-- part.map(checked).distinct.map {
      case false => span(cls := "interaction-drawer__note", child.text <-- summaryText(view, group))
      case true => ResultButton(part.map(_.tone), part.map(_.entries.map(_.tone)),
        part.combineWith(view.label(group.score)).map((current, template) =>
          template.filledIn(Seq(current.correct.toString, current.total.toString))),
        FeedbackPanels.gradingEntries(view, group.part), summaryText(view, group))
    }
  }

  /** What the action column shows: a request (to check, or to check again what failed), the running check or the time
    * of the last one. A new element only when this changes, not with each time.
    */
  private enum Shown {
    case Request(name: LanguageMapContentId)
    case Running, Checked
  }

  /** The check request while one can be asked for (greyed while the answer is missing), else what the check is doing or,
    * where `showChecked`, when it ran.
    */
  private[interactionInfo] def action[F <: InteractionFormat](view: InteractionFeedbackView[F], showChecked: Boolean = true): Modifier[HtmlElement] =
    child.maybe <-- view.gradingAction.map {
      case GradingAction.RetryErrors => Shown.Request(WorkbookLabel.InteractionRow("Retry"))
      case GradingAction.Running => Shown.Running
      case GradingAction.Checked(_) => Shown.Checked
      case GradingAction.Check | GradingAction.Unavailable => Shown.Request(WorkbookLabel.InteractionRow("Check"))
    }.distinct.map {
      case Shown.Request(name) => Some(FeedbackPanels.gradingButton(view, view.label(name)))
      case Shown.Running => Some(span(cls := "interaction-drawer__note", role := "status",
        createFeedbackIcon(UiIcon.FeedbackPending), span(child.text <-- view.label(WorkbookLabel.InteractionRow("Running")))))
      case Shown.Checked => Option.when(showChecked)(span(cls := "interaction-drawer__note", role := "status", child.text <-- checkedAt(view)))
    }

  /** When the latest check ended, counted from now and counted again every half minute, e.g. "Checked 2 min. ago". */
  private[interactionInfo] def checkedAt[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] = {
    val now = EventStream.periodic(30000).map(_ => Instant.now()).startWith(Instant.now())
    view.gradingAction.combineWith(now).map {
      case (GradingAction.Checked(at), current) => Some(at -> InfoUtil.elapsed(at, current))
      case _ => None
    }.distinct.flatMapSwitch {
      case Some((_, InfoUtil.Elapsed.JustNow)) => view.label(WorkbookLabel.InteractionRow("CheckedJustNow"))
      case Some((_, InfoUtil.Elapsed.Minutes(count))) => view.label(WorkbookLabel.InteractionRow("CheckedMinutes")).map(_.filledIn(Seq(count.toString)))
      case Some((_, InfoUtil.Elapsed.Hours(count))) => view.label(WorkbookLabel.InteractionRow("CheckedHours")).map(_.filledIn(Seq(count.toString)))
      case Some((at, InfoUtil.Elapsed.Earlier)) => view.label(WorkbookLabel.InteractionRow("CheckedAt")).map(_.filledIn(Seq(InfoUtil.datetimeFormattedForHumans(at))))
      case None => Val("")
    }
  }
}
