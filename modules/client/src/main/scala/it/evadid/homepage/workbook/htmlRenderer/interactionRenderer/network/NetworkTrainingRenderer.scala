package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.network

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.network.{NetworkDrawing, NetworkTrainerEditor}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{NetworkTrainingInteractionFormat, State}
import it.evadid.workbook.interactions.network.{NetworkAnswer, NetworkTrainingInteraction}

/** The network trainer: the network's drawing with the button opening its editor in full screen. */
case object NetworkTrainingRenderer extends AnswerView.Factory[NetworkTrainingInteractionFormat.type, NetworkTrainingInteraction] {
  override def answerView(fullInfo: FullInfo, e: NetworkTrainingInteraction, answer: AnswerBinding[State[NetworkTrainingInteractionFormat.type]]): AnswerView =
    AnswerView.Card(InteractionEditorLabel.NetworkEditor("Title"), AnswerView.Preview.Shown(div(cls := "network-preview",
      NetworkDrawing(fullInfo, answer.answer.signal.map(_.network).distinct).element,
      Option.when(e.trains)(p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("Trained"), answer.answer.signal.map(current => Seq(current.trainedImages.toString))))))),
      () => editor(fullInfo, e, answer))

  /** The exercise's editor on its `answer`, in the workbook's fullscreen and on its own page. */
  def editor(fullInfo: FullInfo, e: NetworkTrainingInteraction, answer: AnswerBinding[NetworkAnswer]): NetworkTrainerEditor =
    NetworkTrainerEditor(fullInfo, e, answer.answer, answer.reset)
}
