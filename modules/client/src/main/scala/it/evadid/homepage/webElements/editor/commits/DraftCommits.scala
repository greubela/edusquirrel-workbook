package it.evadid.homepage.webElements.editor.commits

import com.raquo.laminar.api.L.*
import com.raquo.laminar.keys.EventProp
import org.scalajs.dom

/** When an editor that keeps drafts outside its answer commits them, shared by the structure editors
  * ([[it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentCommits]]) and text fields
  * ([[it.evadid.homepage.webElements.editor.TextDraftEditor]]): each of the editor's `automatic` commits (computed after a pause in typing) is written by
  * `writeAutomatic`; Ctrl+S `save`s; each commit request (`commitRequests`: running, grading, navigating the history)
  * commits at once (`commitNow`); hiding the page and unmounting `leave` the editor (`unmounted` tells them apart).
  * Its [[binders]] belong to the editor's element.
  */
final class DraftCommits[A](automatic: EventStream[A], writeAutomatic: A => Unit, commitRequests: EventStream[Unit],
    commitNow: () => Unit, save: () => Unit, leave: DraftCommits.Leaving => Unit) {
  private val mountedVar = Var(false)

  /** Whether the editor's element is mounted; drafts are released only while it is not. */
  def mounted: Boolean = mountedVar.now()

  val binders: Seq[Modifier[HtmlElement]] = Seq(
    onMountCallback(_ => mountedVar.set(true)),
    automatic --> writeAutomatic,
    commitRequests --> (_ => commitNow()),
    documentEvents(_.onVisibilityChange).filter(_ => dom.document.hidden) --> (_ => leave(DraftCommits.Leaving.Hidden)),
    onKeyDown.filter(DraftCommits.isSaveShortcut) --> { event => event.preventDefault(); save() },
    onUnmountCallback { _ =>
      mountedVar.set(false)
      leave(DraftCommits.Leaving.Unmounted)
    })
}

object DraftCommits {
  /** The pause in typing after which drafts that read completely commit. */
  val commitDelayMillis: Int = 1000

  /** Why an editor is left: the page was hidden (it may be closed without another task), or the editor unmounted. */
  enum Leaving {
    case Hidden, Unmounted
  }

  /** `visibilitychange`, as the window sees it: it is fired at the document and passes the window first in the capture
    * phase and last when it bubbles.
    */
  val visibilityChange: EventProp[dom.Event] = new EventProp[dom.Event]("visibilitychange")

  /** The page being hidden, before any listener of the document sees it (on the window, capturing). Editors that buffer
    * typed text outside their drafts write it here, so that leaving the editor commits it whatever order the listeners
    * were added in: the commits run in Futures, between two listeners of the same event.
    */
  def pageHiding: EventStream[dom.Event] = windowEvents(_ => visibilityChange.useCapture).filter(_ => dom.document.hidden)

  /** Ctrl+S, or Cmd+S on macOS: editors with drafts commit them. */
  def isSaveShortcut(event: dom.KeyboardEvent): Boolean =
    (event.ctrlKey || event.metaKey) && !event.altKey && event.key.toLowerCase == "s"
}
