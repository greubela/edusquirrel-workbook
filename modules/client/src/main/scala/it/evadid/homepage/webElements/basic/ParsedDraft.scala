package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.workbook.control.DraftText

/** The text a field shows for a parsed value of an answer: what is typed (`text`) and whether it reads as a value
  * (`invalid` where not). A valid draft is written at once (`write`); an invalid one stays local and never reaches
  * the answer. When the answer changes from outside (a reset, a history step, another device), the draft follows
  * [[DraftText.following]]. See `docs/architecture/editor-building-blocks.md` (E1).
  */
final class ParsedDraft[V](answer: Signal[V], write: V => Unit, show: V => String, parse: String => Option[V]) {
  /** Empty until mounted, when it shows the answer. */
  val text: Var[String] = Var("")

  val invalid: Signal[Boolean] = text.signal.map(parse(_).isEmpty).distinct

  /** What the student typed: shown as typed, written where it reads as a value. */
  def typed(typedText: String): Unit = {
    text.set(typedText)
    parse(typedText).foreach(write)
  }

  /** The field's value, input and `aria-invalid`, and the draft following the answer while mounted. */
  def binders: Seq[Modifier[HtmlElement]] = Seq(
    value <-- text.signal,
    onInput.mapToValue --> (typed(_)),
    aria.invalid <-- invalid.map(_.toString),
    answer --> (next => text.update(DraftText.following(_, next, show, parse))))
}
