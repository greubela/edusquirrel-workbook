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
  /** The answer a forced commit would write now: the drafts up to unreadable statements committed. */
  def forcedAnswer: Signal[ProgrammingState]

  /** What reading the drafts a forced commit would write rewrites ([[it.evadid.vm.editing.commits.ProgramCommits.rewrites]]). */
  def forcedRewrites: Signal[Seq[ConversionChange]]

  /** The definitions whose drafts a forced commit of the current drafts leaves, as they change how what follows them
    * reads (`Impossible`); `None` while that commit is computed for the current drafts.
    */
  def forcedLeft: Signal[Option[Seq[StructurePath]]]
}
