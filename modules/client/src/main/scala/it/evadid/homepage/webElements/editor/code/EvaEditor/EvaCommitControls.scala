package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.vm.conversion.ConversionChange
import it.evadid.vm.conversion.layer.StructurePath
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** A language editor that keeps drafts locally until it commits them into the answer (the structure editors). Eva
  * analyses what a forced commit would write instead of the answer, so its language tabs warn while committing would
  * rewrite code, and Run and the green flags reflect what running (which commits first) executes; before a switch it
  * asks the editor to commit ([[EvaEditorContext.commitRequests]]).
  */
trait EvaCommitControls {
  /** How committing the drafts behaves now. */
  def commitPreview: Signal[CommitPreview]
}

/** How committing a structure editor's drafts behaves: everything the editor's automatic commits, its commit button and
  * Eva (tab warnings, Run) decide by. What a forced commit (the drafts up to unreadable statements) writes is computed
  * in a Future; until it is computed for the current drafts (`analysed`), `written`, `rewrites` and `left` are those of
  * earlier drafts.
  *
  * @param pending      whether the drafts change the committed program
  * @param analysed     whether `written`, `rewrites` and `left` are of the current drafts
  * @param written      the answer a forced commit writes
  * @param rewrites     what reading the drafts it commits rewrites
  *                     ([[it.evadid.vm.editing.commits.ProgramCommits.rewrites]]); automatic commits hold those drafts back
  * @param left         the definitions whose drafts it leaves, as they change how what follows them reads (`Impossible`)
  * @param switchesView whether committing switches what the editor shows (e.g. a function's draft holding another
  *                     declaration widens Function Mode to Class Mode); no automatic commit is written meanwhile
  */
final case class CommitPreview(pending: Boolean, analysed: Boolean, written: ProgrammingState,
    rewrites: Seq[ConversionChange], left: Seq[StructurePath], switchesView: Boolean) {
  /** The definitions a forced commit leaves, once analysed for the current drafts. */
  def leftOnceAnalysed: Option[Seq[StructurePath]] = Option.when(analysed)(left)

  /** Whether automatic commits may write the drafts that read without rewriting code: not while committing switches
    * the view.
    */
  def automatic: Boolean = !switchesView
}
