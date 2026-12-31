package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.*
import it.evadid.vm.execution.{ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.live.LiveProgram
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.Future
import scala.util.Random

/** An open editor's live mode, kept while the reader looks at other views: the `script` of what they clicked
  * ([[LiveProgram.script]]), a program of its own beside the answer, which it never changes, and how `run` runs the two
  * together. Eva owns it and [[reset]]s it when it closes; nothing of it is saved.
  */
final class LiveSession(run: (ProgrammingState, ProgramRunRequest) => Future[ProgramRunRecord]) {
  val script: Var[ProgrammingStateTextBased] = Var(LiveProgram.emptyScript)
  private val request = LiveProgram.request(Random.nextInt(Int.MaxValue))

  /** The run whose final state `program` shows. */
  def ran(program: LiveProgram): Future[ProgramRunRecord] = run(program.state, request)

  /** Takes the last action back. */
  def undo(): Unit = script.update(LiveProgram.undone)

  def reset(): Unit = script.set(LiveProgram.emptyScript)
}
