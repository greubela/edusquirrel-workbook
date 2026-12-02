package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.vm.editing.commits.CommitSize
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** A structured answer `S` as the structure editors use it: its sources as shown ([[shown]]), which the editors change,
  * and the commits of those changes into the answer by size ([[CommitSize]]). What reads completely commits about a
  * second after the last change ([[commitDelayMillis]]); everything up to unreadable statements when the editor is left
  * or the page hidden ([[binders]]). Until then the changes are a TEMPORARY answer, which grading and syncing skip.
  */
final class CommittedAnswer[S](answer: Var[S])(using sources: FragmentSource[S]) {
  /** The sources as the editors show and change them, committed or not. Committing does not change them, so the editors
    * do not reload their text (which could drop keystrokes not yet written).
    */
  val shown: Var[S] = answer.zoomLazy(sources.edited)((current, view) => sources.withEdited(current, view)).distinct

  /** The shown sources for single actions (adding classes and members, deleting): what reads completely commits at once. */
  val committingActions: Var[S] = answer.zoomLazy(sources.edited)((current, view) =>
    sources.committed(sources.withEdited(current, view), CommitSize.Easy))

  /** The answer with its committed and uncommitted sources. */
  def signal: Signal[S] = answer.signal
  def now(): S = answer.now()

  /** Commits what is uncommitted up to `upTo`; an answer without such changes is left as it is. */
  def commit(upTo: CommitSize): Unit = {
    val current = answer.now()
    val next = sources.committed(current, upTo)
    if next != current then answer.set(next)
  }

  /** The commit timing of an editor element showing this answer. */
  val binders: Seq[Modifier[HtmlElement]] = Seq(
    answer.signal.changes.debounce(CommittedAnswer.commitDelayMillis) --> (_ => commit(CommitSize.Easy)),
    documentEvents(_.onVisibilityChange).filter(_ => dom.document.hidden) --> (_ => commit(CommitSize.Unreadable)),
    // After the fragment editors have written what they still buffer (they write in a Future of their own unmount).
    onUnmountCallback(_ => Future.unit.flatMap(_ => Future(commit(CommitSize.Unreadable)))))
}

object CommittedAnswer {
  /** The pause in typing after which changes that read completely commit. */
  val commitDelayMillis: Int = 1000
}
