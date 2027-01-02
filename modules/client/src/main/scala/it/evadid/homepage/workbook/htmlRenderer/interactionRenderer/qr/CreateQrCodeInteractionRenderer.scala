package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.qr

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.qr.{QrCodeEditor, QrCodeView}
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{QrCodeInteractionFormat, State}
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction

case object CreateQrCodeInteractionRenderer extends AnswerView.Factory[QrCodeInteractionFormat.type, CreateQrCodeInteraction] {
  override def answerView(fullInfo: FullInfo, element: CreateQrCodeInteraction,
      answer: AnswerBinding[State[QrCodeInteractionFormat.type]]): AnswerView =
    AnswerView.Card(InteractionEditorLabel.QrEditor("Title"), AnswerView.Preview.Shown(QrCodeView.preview(fullInfo, answer.answer.signal, element.requirements)),
      () => QrCodeEditor(fullInfo, answer.answer, element.requirements))
}
