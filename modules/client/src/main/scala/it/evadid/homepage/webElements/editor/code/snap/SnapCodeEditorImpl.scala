package it.evadid.homepage.webElements.editor.code.snap

import com.raquo.airstream.ownership.Owner
import com.raquo.airstream.state.Var
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.state.*
import it.evadid.homepage.webElements.basic.PreviewTurns
import org.scalajs.dom
import org.scalajs.dom.html.Canvas
import com.raquo.airstream.ownership.Subscription
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.Try

trait SnapCodeEditorImpl {

  /** Completes once the native runtime and `language`'s dictionary are loaded: DOM consumers render then
    * ([[SnapCodeEditorImpl.whileMounted]]).
    */
  def ready(language: HumanLanguage): Future[Unit] = Future.unit

  /** Like `ready`, for a preview mounted as `element` until `owner` ends: it then waits for its turn among the page's
    * previews ([[PreviewTurns]]), so the page responds between them and those near the visible area draw first.
    */
  final def readyToPreview(language: HumanLanguage, element: dom.Element, owner: Owner): Future[Unit] =
    loaded(language).flatMap(_ => PreviewTurns.turnFor(element, owner)).map(_ => ())

  /** Like `ready`, but waiting passively: a slow runtime does not end a preview, which fails only when loading fails. */
  protected def loaded(language: HumanLanguage): Future[Unit] = ready(language)

  def changeLanguage(humanLanguage: HumanLanguage): Unit

  /** The label beside palette blocks new to the exercise ([[LibraryBlock.isNew]]), in the reader's language. */
  def labelNewBlocks(label: String): Unit = ()

  /** Mount the complete interactive Snap editor bound to `project` ([[SnapProjectBinding]]) until `owner` ends, and
    * keep its Morphic world ticking. A `None` project is not shown as Snap: Snap keeps its project and writes nothing.
    */
  def renderEditorInto(project: Var[Option[ProgrammingStateSnapStructured]], canvas: Canvas, config: SnapCodeEditorConfig)(
      using owner: Owner): Unit

  /** Only the scripts of project `xml`, as an image of their size; none while the session's own editor runs. */
  def previewImage(xml: String, config: SnapCodeEditorConfig): Option[SnapBlockImage]

  /** Write pending Snap edits, including an unfinished slot text, into the bound project now. */
  def publishProjectChanges(): Unit

  def flushPendingProjectChanges(): Unit

  /** Start driving the Morphic world. Snap controls only become responsive while cycles run. */
  def startWorldCycles(): Unit

  /** Pause Morphic updates without destroying the mounted editor. */
  def pauseWorldCycles(): Unit

  /** Remove custom tabs and, when requested, Snap's standard library too. */
  def removeAllLibraries(includeDefaultLibraries: Boolean = false): Unit

  def destroy(): Unit
}

object SnapCodeEditorImpl {

  /** Hands `ready`'s outcome to `use` unless `owner` (a mounted element's) has ended before it completed. `use` runs
    * outside any Airstream transaction, so the Vars it sets read back at once (as the native session's language must
    * before it draws).
    */
  def whileMounted(ready: Future[Unit], owner: Owner)(use: Try[Unit] => Unit): Unit = {
    val lifetime = new Subscription(owner, () => ())
    ready.onComplete(outcome => if !lifetime.isKilled then use(outcome))
  }
}
