package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.history.AnswerNavigation

import java.time.Instant

/** Where an answer stands in its history ([[AnswerNavigation]]), and the request to restore where a choice leads. Its
  * [[buttons]] are the one history group of every editor: Eva shows it in its toolbar, [[EditorShell]] beside the side
  * tabs of every other editor ([[docs/architecture/editor-architecture.md]]).
  */
final case class AnswerHistory[S](navigation: Signal[AnswerNavigation[S]],
    navigate: (AnswerNavigation[S] => Option[AnswerNavigation.Target]) => Unit) {

  /** Reset, back, forward and latest as icons named by their titles; each restores an earlier answer with the feedback
    * it had and is disabled where it has nowhere to go.
    */
  def buttons(labels: AnswerHistory.Labels): Element = {
    type Choice = AnswerNavigation[S] => Option[AnswerNavigation.Target]

    def entry(icon: UiIcon, label: Signal[String], choose: Choice) =
      AnswerHistory.button(icon, label, disabled <-- navigation.map(choose(_).isEmpty).distinct, onClick --> (_ => navigate(choose)))

    AnswerHistory.group(labels.group,
      entry(UiIcon.Reset, labels.reset, _.reset), entry(UiIcon.HistoryBack, labels.back, _.back),
      entry(UiIcon.HistoryForward, labels.forward, _.forward), entry(UiIcon.HistoryLatest, labels.latest, _.latest))
  }

  /** The same choices around where the answer stands, e.g. "3/7 (27.12.2026 20:28)": "0/7" at the default, the draft
    * after the written answers ([[AnswerNavigation]]). `position` fills a template "_/_" or "_/_ (_)" (with the time the
    * answer was written) and `draft` one "_" (with the number of written answers).
    */
  def stepper(labels: AnswerHistory.Labels, position: Signal[String], positionAt: Signal[String], draft: Signal[String]): Element = {
    type Choice = AnswerNavigation[S] => Option[AnswerNavigation.Target]

    def entry(icon: UiIcon, label: Signal[String], choose: Choice) =
      AnswerHistory.button(icon, label, cls := "answer-stepper__button",
        disabled <-- navigation.map(choose(_).isEmpty).distinct, onClick --> (_ => navigate(choose)))

    val where: Signal[(Int, Int, Option[Instant])] = navigation.map(current => (current.position, current.steps.size, current.steps.lift(current.position).map(_.at))).distinct
    val text = where.combineWith(position, positionAt, draft).map { (at, count, time, plain, timed, drafted) =>
      if at >= count then drafted.filledIn(Seq(count.toString))
      else time.fold(plain.filledIn(Seq((at + 1).toString, count.toString)))(written =>
        timed.filledIn(Seq((at + 1).toString, count.toString, InfoUtil.datetimeFormattedInFull(written))))
    }
    div(cls := "answer-stepper", role := "group", aria.label <-- labels.group,
      entry(UiIcon.Reset, labels.reset, _.reset), entry(UiIcon.HistoryBack, labels.back, _.back),
      span(cls := "answer-stepper__position", role := "status", child.text <-- text),
      entry(UiIcon.HistoryForward, labels.forward, _.forward), entry(UiIcon.HistoryLatest, labels.latest, _.latest))
  }
}

object AnswerHistory {
  /** Buttons that move through states, such as the answer's history or a simulator's run, as one group named `label`. */
  def group(label: Signal[String], buttons: HtmlElement*): HtmlElement =
    div(cls := "answer-history", role := "group", aria.label <-- label, buttons)

  /** One button of a [[group]]: an icon named by its title. */
  def button(icon: UiIcon, label: Signal[String], content: Modifier[HtmlElement]*): HtmlElement =
    L.button(typ := "button", title <-- label, aria.label <-- label, icon.element, content)

  /** The group's name and its buttons' titles. */
  final case class Labels(group: Signal[String], reset: Signal[String], back: Signal[String], forward: Signal[String],
      latest: Signal[String])

  object Labels {
    def fromContent(text: LanguageMapContentId => Signal[String]): Labels =
      Labels(text(InteractionEditorLabel.Editor("History")), text(InteractionEditorLabel.Editor("Reset")),
        text(InteractionEditorLabel.Editor("HistoryBack")), text(InteractionEditorLabel.Editor("HistoryForward")),
        text(InteractionEditorLabel.Editor("HistoryLatest")))
  }

  /** `interaction`'s history in `interactions`, which owns the exercise's default answer. */
  def of[F <: InteractionFormat](interactions: InteractionController, interaction: WorkbookInteractionElement[F]): AnswerHistory[InteractionFormat.State[F]] =
    AnswerHistory(interactions.navigationSignal(interaction), choose => interactions.navigate(interaction, choose))
}
