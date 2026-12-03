package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.vm.conversion.ConversionChange
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** A language editor that keeps drafts locally until it commits them into the answer (the structure editors). Eva
  * analyses what a forced commit would write instead of the answer, so its language tabs and the run button warn while
  * committing would rewrite code; before a switch it asks the editor to commit ([[EvaEditorContext.commitRequests]]).
  */
trait EvaCommitControls {
  /** The answer a forced commit would write now: the drafts up to unreadable statements committed. */
  def forcedAnswer: Signal[ProgrammingState]

  /** What reading the drafts a forced commit would write rewrites ([[it.evadid.vm.editing.commits.ProgramCommits.rewrites]]). */
  def forcedRewrites: Signal[Seq[ConversionChange]]
}
