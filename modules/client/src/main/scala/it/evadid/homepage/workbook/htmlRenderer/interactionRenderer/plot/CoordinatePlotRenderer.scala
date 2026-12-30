package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.plot

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.plot.CoordinatePlotEditor
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionFormat.{CoordinatePlotInteractionFormat, State}
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction

case object CoordinatePlotRenderer extends AnswerView.Factory[CoordinatePlotInteractionFormat.type, CoordinatePlotInteraction] {
  override def answerView(fullInfo: FullInfo, e: CoordinatePlotInteraction,
      answer: AnswerBinding[State[CoordinatePlotInteractionFormat.type]]): AnswerView =
    AnswerView.Inline(CoordinatePlotEditor(fullInfo, e, answer.answer).getDomElement())
}
