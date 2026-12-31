package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.number.{ReadNumber, TextSpan}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.NumberSpinner
import it.evadid.homepage.webElements.editor.NumberReadingView
import it.evadid.homepage.workbook.htmlRenderer.{AnswerBinding, AnswerView}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.InteractionFormat.{State, TextInteractionFormat}
import it.evadid.workbook.interactions.basic.NumberInteraction

/** A number answer: its label, a one-line field with the spinner of its mode ([[NumberSpinner]]) and below it how the
  * field reads what is typed ([[NumberReadingView]]). The parts the reading ignores are marked in red by a layer under
  * the field that holds the same text, transparent but for the marks, and scrolls with it.
  */
object HtmlNumberInteractionRenderer extends AnswerView.Factory[TextInteractionFormat.type, NumberInteraction] {

  override def answerView(fullInfo: FullInfo, element: NumberInteraction, answer: AnswerBinding[State[TextInteractionFormat.type]]): AnswerView = {
    val draft = answer.textDraft(identity, (_, typed) => typed)
    val marks = div(cls := "number-answer__marks", aria.hidden := true, children <-- draft.text.map(marked))
    val field = input(typ := "text", cls := "number-answer__input", draft.binders,
      element.label.map(label => aria.label <-- fullInfo.signals.textSignal(label)),
      inContext(self => onScroll --> (_ => marks.ref.scrollLeft = self.ref.scrollLeft)))
    val uncommitted = fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))
    val spinner = NumberSpinner(draft.withUncommittedMark(div(cls := "number-answer__field", marks, field), uncommitted), element.mode,
        () => field.ref.value, stepped => {
      draft.typed(stepped)
      draft.flush()
    })
    AnswerView.Inline(div(cls := "number-answer__body",
      label(cls := "number-answer__line",
        element.label.map(label => span(cls := "number-answer__label", text <-- fullInfo.signals.textSignal(label))),
        spinner),
      NumberReadingView.element(fullInfo, draft.text, element.mode)), "number-answer")
  }

  /** `text` in pieces, the ignored ones ([[ReadNumber.ignoredIn]]) marked. */
  private def marked(text: String): Seq[Node] = {
    val ignored = ReadNumber.ignoredIn(text)
    val ends = (0 +: ignored.flatMap(span => Seq(span.start, span.end)) :+ text.length).distinct
    ends.zip(ends.drop(1)).filter(_ < _).map((start, end) =>
      if ignored.contains(TextSpan(start, end)) then span(cls := "number-answer__ignored", text.substring(start, end))
      else span(text.substring(start, end)))
  }
}
