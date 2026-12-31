package it.evadid.homepage.webElements.editor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.NumberSpinner
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.grading.{NumberMode, ReadNumber}

/** A one-line field for a number typed as text, `draft`, with the spinner of `mode` ([[NumberSpinner]]); over the field's
  * right end it shows how it reads what is typed ([[NumberReadingView]]). The parts the reading ignores are marked in
  * red by a layer under the field that holds the same text, transparent but for the marks, and scrolls with it. Both
  * follow the text once typing rests ([[TextDraft.settled]]); while typing, the marks are hidden. Number answers and the
  * network trainer's weights use it.
  */
object NumberField {
  def apply(fullInfo: FullInfo, draft: TextDraft[?], mode: NumberMode, name: Option[Signal[String]]): HtmlElement = {
    val marks = div(cls := "number-answer__marks", aria.hidden := true, children <-- draft.text.combineWith(draft.settled)
      .map((typed, settled) => if typed == settled then marked(typed) else List(span(typed))))
    val field = input(typ := "text", cls := "number-answer__input", draft.binders, name.map(aria.label <-- _),
      inContext(self => onScroll --> (_ => marks.ref.scrollLeft = self.ref.scrollLeft)))
    val uncommitted = fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))
    val reading = NumberReadingView.element(fullInfo, draft.settled, mode)
    NumberSpinner(draft.withUncommittedMark(div(cls := "number-answer__field", marks, field, reading), uncommitted), mode,
      () => field.ref.value, stepped => {
        draft.typed(stepped)
        draft.flush()
      })
  }

  /** `text` in pieces ([[ReadNumber.pieces]]), the ignored ones marked. */
  private def marked(text: String): Seq[Node] =
    ReadNumber.pieces(text).map((piece, ignored) => if ignored then span(cls := "number-answer__ignored", piece) else span(piece))
}
