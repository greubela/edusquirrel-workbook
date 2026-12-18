package it.evadid.facades

import com.raquo.airstream.state.Var
import it.evadid.core.util.browser.{JsDom, JsDomSuite}
import org.scalajs.dom
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js
import scala.util.Try

/** Suites exercising CodeMirror components against the vendored bundle the site loads, without the browser loader. */
private[evadid] trait CodeMirrorSuite extends JsDomSuite {
  /** Publishes the libraries global (the bundle's exports, as the facade's loader does) for one test. */
  protected def withLibraries[A](body: js.Dynamic => Future[A]): Future[A] = CodeMirrorSuite.loaded().flatMap { libraries =>
    restoringGlobals("EduSquirrelCodeMirrorLibraries") {
      js.Dynamic.global.globalThis.EduSquirrelCodeMirrorLibraries = libraries
      body(libraries)
    }
  }

  protected def host(): dom.Element = {
    val element = dom.document.createElement("div")
    dom.document.body.appendChild(element)
    element
  }

  /** Decorations of a set as (covered text, CSS class) in document order. */
  protected def decorated(set: js.Dynamic, doc: js.Dynamic): List[(String, String)] = {
    val found = js.Array[(String, String)]()
    set.between(0, doc.length, ((from: Int, to: Int, value: js.Dynamic) => {
      found.push(doc.sliceString(from, to).asInstanceOf[String] -> value.spec.selectDynamic("class").asInstanceOf[String])
      ()
    }): js.Function3[Int, Int, js.Dynamic, Unit])
    found.toList
  }
}

private[evadid] object CodeMirrorSuite {
  private val require = js.Dynamic.global.selectDynamic("require")
  private val cache = Var(Option.empty[js.Dynamic])

  /** The vendored bundle's exports, loaded once: Node requires the ES module synchronously (the test runner cannot
    * evaluate dynamic imports).
    */
  def loaded(): Future[js.Dynamic] = Future.fromTry(Try(cache.now().getOrElse {
    val module = require(JsDom.root + "/resources/programs/20261211CodeMirror/codemirror.js")
    val libraries = js.Dynamic.literal()
    js.Object.keys(module.asInstanceOf[js.Object]).foreach(key => libraries.updateDynamic(key)(module.selectDynamic(key)))
    cache.set(Some(libraries))
    libraries
  }))

  /** Undoes or redoes, as the bundle's history keymap binds the commands (it exports the keymap, not the commands). */
  def undo(libs: js.Dynamic, view: js.Dynamic): Boolean = historyCommand(libs, "Mod-z")(view).asInstanceOf[Boolean]

  def redo(libs: js.Dynamic, view: js.Dynamic): Boolean = historyCommand(libs, "Mod-y")(view).asInstanceOf[Boolean]

  private def historyCommand(libs: js.Dynamic, key: String): js.Dynamic =
    libs.historyKeymap.asInstanceOf[js.Array[js.Dynamic]].find(_.key.asInstanceOf[String] == key).get.run

  /** The changes `spec` makes to a document of `length` characters (the bundle exports no `ChangeSet`). */
  def changes(libs: js.Dynamic, spec: js.Dynamic, length: Int): js.Dynamic =
    libs.EditorState.create(js.Dynamic.literal(doc = " " * length)).changes(spec)

  /** Presses `key` in `view` as the browser does, through the editor's keydown handling: whether a binding ran. */
  def press(view: js.Dynamic, key: String, shift: Boolean = false): Boolean = {
    val event = js.Dynamic.newInstance(JsDom.window.KeyboardEvent)("keydown",
      js.Dynamic.literal(key = key, shiftKey = shift, bubbles = true, cancelable = true))
    view.contentDOM.dispatchEvent(event)
    event.defaultPrevented.asInstanceOf[Boolean]
  }
}
