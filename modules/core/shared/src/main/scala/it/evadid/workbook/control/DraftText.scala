package it.evadid.workbook.control

import it.evadid.vm.editing.commits.SourceDiff
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.UpdateImportance.{MAJOR, MINOR}

/** The rule for the text a field shows for a value of an answer when the answer changes from outside (a reset, a
  * history step, another device): the draft is kept where it already reads as the new value (`0.50` for `0.5`), else
  * the new value is shown, also in place of an invalid draft. Text typed and not yet committed is merged with the
  * change instead: where both changed the same lines, what is typed wins. An editor's own writes thus never reformat
  * what is typed. Every draft follows it (`ParsedDraft`, `TextDraft`); see
  * `docs/architecture/editor-building-blocks.md` (E1).
  */
object DraftText {
  /** For drafts that write every valid value at once (`ParsedDraft`): they never hold an uncommitted valid draft. */
  def following[V](draft: String, next: V, show: V => String, parse: String => Option[V]): String =
    if parse(draft).contains(next) then draft else show(next)

  /** For text drafts that commit later (`TextDraft`): a `draft` typed on `base` that differs from it is merged with
    * `next` ([[SourceDiff.merged]], the draft winning where both changed the same lines); otherwise the draft follows
    * `next`. `same` tells texts that show the same answer.
    */
  def followingText(draft: String, base: String, next: String, same: (String, String) => Boolean = _ == _): String =
    if same(draft, next) then draft
    else if same(draft, base) then next
    else SourceDiff.merged(base, draft, next)

  /** How a text draft is committed into the answer: automatically after a pause in typing as a MINOR step, else
    * (leaving the field, Ctrl+S, a commit request, hiding the page, unmounting) as a MAJOR one, which also upgrades an
    * answer an automatic commit wrote.
    */
  enum Commit(val importance: UpdateImportance) {
    case Automatic extends Commit(MINOR)
    case Explicit extends Commit(MAJOR)
  }
}
