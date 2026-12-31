package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.*
import it.evadid.vm.execution.{ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.live.{LiveProgram, LiveProgress}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Random

/** An open editor's live mode, kept while the reader looks at other views, also while a click runs: its `progress`
  * ([[LiveProgress]]), whose script is a program of its own beside the answer, which it never changes, and how `run` runs
  * the two together. Eva owns it and [[reset]]s it when it closes; nothing of it is saved.
  */
final class LiveSession(run: (ProgrammingState, ProgramRunRequest) => Future[ProgramRunRecord]) {
  private val current = Var(LiveProgress())
  private val request = LiveProgram.request(Random.nextInt(Int.MaxValue))

  val progress: Signal[LiveProgress] = current.signal

  private def ran(program: LiveProgram): Unit =
    run(program.state, request).onComplete(result => current.update(_.ran(program, result)))

  /** Applies `change` and runs what it leaves to run. */
  private def change(change: LiveProgress => LiveProgress): Unit = {
    val next = change(current.now())
    current.set(next)
    if next.busy then ran(next.trying.fold(next.program)(_.program))
  }

  /** Shows the live mode of `answer`. */
  def show(answer: ProgrammingStateTextBased): Unit = change(_.showing(answer))

  /** Tries the line a click makes. */
  def click(line: String): Unit = change(_.clicked(line))

  /** Takes the last action back. */
  def undo(): Unit = change(_.undone)

  /** Takes all actions back. */
  def restart(): Unit = change(_.restarted)

  def inspect(name: String): Unit = current.update(_.inspecting(name))

  def close(name: String): Unit = current.update(_.closing(name))

  def reset(): Unit = current.set(LiveProgress())
}
