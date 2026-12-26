package it.evadid.workbook.control

/** The rule for the text a field shows for a value of an answer when the answer changes from outside (a reset, a
  * history step, another device): the draft is kept where it already reads as the new value (`0.50` for `0.5`), else
  * the new value is shown, also in place of an invalid draft. An editor's own writes thus never reformat what is
  * typed. Every draft field follows it (`ParsedDraft`, `TextDraftEditor`); see `docs/architecture/editor-building-blocks.md` (E1).
  */
object DraftText {
  def following[V](draft: String, next: V, show: V => String, parse: String => Option[V]): String =
    if parse(draft).contains(next) then draft else show(next)
}
