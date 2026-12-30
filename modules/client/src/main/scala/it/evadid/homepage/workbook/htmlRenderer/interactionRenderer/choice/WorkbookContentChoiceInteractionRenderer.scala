package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.choice

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView, InlineMarkdown}
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import it.evadid.workbook.abstractions.InteractionFormat.{ChoiceInteractionFormat, State}
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction

case object WorkbookContentChoiceInteractionRenderer extends AnswerView.Factory[ChoiceInteractionFormat.type, WorkbookContentChoiceInteraction] {
  override def answerView(fullInfo: FullInfo, e: WorkbookContentChoiceInteraction, answer: AnswerBinding[State[ChoiceInteractionFormat.type]]): AnswerView = {
    val state = answer.answer
    // Options that a failed check found wrong are marked until the answer changes.
    val wrong = answer.wrongParts
    AnswerView.Inline(fieldSet(cls := "choice-interaction",
      legend(InlineMarkdown.element(fullInfo.signals.textSignal(e.config.instruction))),
      e.options.zipWithIndex.map { (option, index) =>
        label(
          cls("answer-part--wrong") <-- wrong.map(_.contains(index)),
          input(typ := (if e.config.allowMultipleSelected.contains(true) then "checkbox" else "radio"), nameAttr := answer.radioGroup(e.elementId.text),
            checked <-- state.signal.map(_.selectedOptions.contains(option)),
            onChange.mapToChecked --> (selected => state.update(e.select(_, index, selected)))),
          WorkbookContentView(fullInfo, option.content))
      }
    ))
  }
}
