package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.history.AnswerNavigation

/** Where an answer stands in its history ([[AnswerNavigation]]), and the request to restore where a choice leads. Its
  * [[buttons]] are the one history group of every editor: Eva shows it in its toolbar, [[EditorShell]] beside the side
  * tabs of every other editor ([[docs/architecture/editor-architecture.md]]).
  */
final case class AnswerHistory[S](navigation: Signal[AnswerNavigation[S]],
    navigate: (AnswerNavigation[S] => Option[AnswerNavigation.Target[S]]) => Unit) {

  /** Reset, back, forward and latest as icons named by their titles; each restores an earlier answer with the feedback
    * it had and is disabled where it has nowhere to go.
    */
  def buttons(labels: AnswerHistory.Labels): Element = {
    type Choice = AnswerNavigation[S] => Option[AnswerNavigation.Target[S]]

    def entry(icon: UiIcon, label: Signal[String], choose: Choice) =
      button(typ := "button", title <-- label, aria.label <-- label, icon.element,
        disabled <-- navigation.map(choose(_).isEmpty).distinct, onClick --> (_ => navigate(choose)))

    div(cls := "answer-history", role := "group", aria.label <-- labels.group,
      entry(UiIcon.Reset, labels.reset, _.reset), entry(UiIcon.HistoryBack, labels.back, _.back),
      entry(UiIcon.HistoryForward, labels.forward, _.forward), entry(UiIcon.HistoryLatest, labels.latest, _.latest))
  }
}

object AnswerHistory {
  /** The group's name and its buttons' titles. */
  final case class Labels(group: Signal[String], reset: Signal[String], back: Signal[String], forward: Signal[String],
      latest: Signal[String])

  object Labels {
    def fromContent(text: LanguageMapContentId => Signal[String]): Labels =
      Labels(text(InteractionEditorLabel.Editor("History")), text(InteractionEditorLabel.CodeTaskToggle("Reset")),
        text(InteractionEditorLabel.Editor("HistoryBack")), text(InteractionEditorLabel.Editor("HistoryForward")),
        text(InteractionEditorLabel.Editor("HistoryLatest")))
  }

  /** `interaction`'s history in `interactions`, which owns the exercise's default answer. */
  def of[F <: InteractionFormat](interactions: InteractionController, interaction: WorkbookInteractionElement[F]): AnswerHistory[InteractionFormat.State[F]] =
    AnswerHistory(interactions.navigationSignal(interaction), choose => interactions.navigate(interaction, choose))
}
