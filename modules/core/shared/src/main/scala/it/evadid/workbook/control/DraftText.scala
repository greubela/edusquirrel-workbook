package it.evadid.workbook.control

import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.UpdateImportance.{MAJOR, MINOR}

/** The rule for the text a field shows for a value of an answer when the answer changes from outside (a reset, a
  * history step, another device): what is typed locally and not yet committed wins; otherwise the draft is kept where
  * it already reads as the new value (`0.50` for `0.5`), else the new value is shown, also in place of an invalid
  * draft. An editor's own writes thus never reformat what is typed. Every draft field follows it (`ParsedDraft`,
  * `TextDraft`); see `docs/architecture/editor-building-blocks.md` (E1).
  */
object DraftText {
  /** For drafts that write every valid value at once (`ParsedDraft`): they never hold an uncommitted valid draft, so
    * only the second part of the rule applies.
    */
  def following[V](draft: String, next: V, show: V => String, parse: String => Option[V]): String =
    if parse(draft).contains(next) then draft else show(next)

  /** For text drafts that commit later (`TextDraft`): a `draft` typed on `base` and differing from it is uncommitted
    * and stays when the answer changes to `next`; otherwise the draft follows `next`. `same` tells texts that show the
    * same answer apart from other texts.
    */
  def followingText(draft: String, base: String, next: String, same: (String, String) => Boolean = _ == _): String =
    if !same(draft, base) || same(draft, next) then draft else next

  /** How a text draft is committed into the answer: automatically after a pause in typing as a MINOR step, else
    * (leaving the field, Ctrl+S, a commit request, hiding the page, unmounting) as a MAJOR one, which also upgrades an
    * answer an automatic commit wrote.
    */
  enum Commit(val importance: UpdateImportance) {
    case Automatic extends Commit(MINOR)
    case Explicit extends Commit(MAJOR)
  }
}
