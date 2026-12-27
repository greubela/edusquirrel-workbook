package it.evadid.homepage.webElements.editor.code

import it.evadid.core.datastructures.language.LanguageConfig

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{AppLanguage, LanguageMapContentId}
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import munit.FunSuite
import com.raquo.laminar.nodes.RootNode
import org.scalajs.dom
import scala.scalajs.js
import scala.util.control.NonFatal
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import scala.util.Try
import scala.concurrent.{ExecutionContext, Future, Promise}

/** Real mount ownership for editor tests, including unmount cleanup. */
trait EditorDomSuite extends FunSuite {
  /** UI elements under test belong to the page's state, as on a page. */
  protected def pageInfo: FullInfo = HtmlFullWorkbookApp.fullInfo

  /** Opens a one-section workbook holding `interactions` in the page's own state while `body` runs. */
  protected def inOpenWorkbook[T](interactions: WorkbookElement*)(body: => T): T = {
    openWorkbook(interactions)
    try body finally pageInfo.workbookNavigationControl.changeWorkbook(None)
  }

  /** Opens the workbook of [[inOpenWorkbook]] until `body`'s future completes. */
  protected def inOpenWorkbookAsync[T](interactions: WorkbookElement*)(body: => Future[T]): Future[T] = {
    openWorkbook(interactions)
    Try(body).fold(Future.failed, identity).transform { outcome =>
      pageInfo.workbookNavigationControl.changeWorkbook(None)
      outcome
    }(using ExecutionContext.global)
  }

  private def openWorkbook(interactions: Seq[WorkbookElement]): Unit = {
    val section = WorkbookSection(ElementId("ui-section"), WorkbookSectionMetadata(LanguageMapContentId("ui/section")), interactions)
    val workbook = Workbook(ElementId("ui/workbook"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("ui/title"),
      LanguageConfig(Seq(AppLanguage.English))), Seq(section))
    pageInfo.workbookNavigationControl.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(section)), Map.empty)))
  }

  private val globals = js.Dynamic.global.globalThis

  /** jsdom window properties installed as globals for the suite; a suite may add the ones its components use. */
  protected def jsdomGlobals: List[String] = List("window", "document", "Element", "HTMLElement", "Node", "HTMLInputElement", "HTMLTextAreaElement", "HTMLSelectElement", "HTMLButtonElement", "ResizeObserver")

  private lazy val names = jsdomGlobals.distinct
  private val previous = Var(List.empty[(String, js.Dynamic)])

  private def window = EditorDomSuite.window

  override def beforeAll(): Unit = {
    previous.set(names.map(name => name -> js.Dynamic.global.Object.getOwnPropertyDescriptor(globals, name)))
    names.foreach(name => globals.updateDynamic(name)(if name == "window" then window else window.selectDynamic(name)))
  }

  override def afterAll(): Unit = {
    previous.now().foreach { (name, descriptor) =>
      if js.isUndefined(descriptor) then js.special.delete(globals, name)
      else js.Dynamic.global.Object.defineProperty(globals, name, descriptor)
    }
  }

  /** Polls until `condition` holds, for views that compute in Futures or after a debounce. */
  protected def eventually(condition: => Boolean, clue: => String = "", attempts: Int = 300): Future[Unit] = {
    val promise = Promise[Unit]()

    def poll(remaining: Int): Unit =
      if Try(condition).getOrElse(false) then promise.success(())
      else if remaining <= 0 then promise.failure(AssertionError(s"Condition not reached. $clue"))
      else scala.scalajs.js.timers.setTimeout(10)(poll(remaining - 1))

    poll(attempts)
    promise.future
  }

  /** Clicks the green flag of `line` as CodeMirror's run gutter renders it in `editor` (a `.code-mirror-editor`), on its
    * icon: jsdom loads no CodeMirror, so the flag is added for the click and removed after it.
    */
  protected def clickRunFlag(editor: dom.Element, line: Int): Unit = {
    val flag = dom.document.createElement("button")
    flag.setAttribute("class", "cm-edusquirrel-run-flag")
    flag.setAttribute("data-line", line.toString)
    val icon = dom.document.createElement("span")
    flag.appendChild(icon)
    editor.appendChild(flag)
    icon.asInstanceOf[dom.html.Element].click()
    flag.remove()
  }

  /** The mounts of the running test, each its host and Laminar root, and what failed to unmount. */
  private val mounts = Var(Vector.empty[(dom.Element, RootNode)])
  private val unmountFailures = Var(Vector.empty[Throwable])

  /** Mounts `element` in a host of its own in the shared document; the returned function unmounts it and removes the
    * host. A mount the test leaves open is released after it ([[afterEach]]).
    */
  protected def mount(element: Element): () => Unit = {
    val host = dom.document.createElement("div")
    dom.document.body.appendChild(host)
    val mounted = host -> render(host, element)
    mounts.update(_ :+ mounted)
    () => release(mounted)
  }

  /** Unmounts once; a failure is kept for [[afterEach]], since a callback that throws stops Laminar releasing the rest. */
  private def release(mounted: (dom.Element, RootNode)): Unit =
    if mounts.now().exists(_ eq mounted) then {
      mounts.update(_.filterNot(_ eq mounted))
      try mounted._2.unmount()
      catch {
        case NonFatal(failure) => unmountFailures.update(_ :+ failure); throw failure
      }
      finally mounted._1.remove()
    }

  /** Suites share one document per test runner: each test releases its mounts, unmounts cleanly and leaves nothing in
    * the document for a later suite to find.
    */
  override def afterEach(context: AfterEach): Unit = {
    val body = EditorDomSuite.window.document.body.asInstanceOf[dom.Element]
    try {
      mounts.now().foreach(mounted => Try(release(mounted)))
      val failed = unmountFailures.now()
      assert(failed.isEmpty, s"unmounting failed: ${failed.mkString("; ")}")
      val left = (0 until body.children.length).map(index => body.children(index).outerHTML.take(200))
      assert(left.isEmpty, s"the test left elements in the document: ${left.mkString(" | ")}")
    } finally {
      unmountFailures.set(Vector.empty)
      body.innerHTML = ""
      super.afterEach(context)
    }
  }
}

object EditorDomSuite {
  /** One jsdom window for the whole test run. Libraries cache DOM nodes from the first document they see
    * (Laminar keeps its HTML parser container), so a window per suite would leak nodes across windows.
    */
  lazy val window: js.Dynamic = {
    val req = js.Dynamic.global.selectDynamic("require")
    val created = js.Dynamic.newInstance(req(js.Dynamic.global.process.cwd().asInstanceOf[String] + "/node_modules/jsdom").JSDOM)(
      "<html><body></body></html>", js.Dynamic.literal(url = "http://localhost/")).window
    installBrowserApis(created)
    created
  }

  /** Browser APIs jsdom lacks, so components use them as in a browser. jsdom has no layout: a ResizeObserver
    * never reports, no element lies at a point, an animation frame is the next task, a modal dialog only
    * toggles its `open` attribute and a popover only reports being hidden.
    */
  private def installBrowserApis(window: js.Dynamic): Unit = {
    if js.isUndefined(window.ResizeObserver) then window.updateDynamic("ResizeObserver")(js.constructorOf[NoLayoutResizeObserver])
    if js.isUndefined(window.document.elementFromPoint) then
      window.document.updateDynamic("elementFromPoint")(((_: Double, _: Double) => null): js.Function2[Double, Double, js.Any])
    if js.isUndefined(window.requestAnimationFrame) then {
      window.updateDynamic("requestAnimationFrame")(((callback: js.Function1[Double, Any]) =>
        window.setTimeout((() => callback(window.performance.now().asInstanceOf[Double])): js.Function0[Any], 0)
        ): js.Function1[js.Function1[Double, Any], js.Dynamic])
      window.updateDynamic("cancelAnimationFrame")(((handle: js.Any) => window.clearTimeout(handle)): js.Function1[js.Any, js.Dynamic])
    }
    // A popover only toggles; hiding reports its new state as a browser's toggle event does.
    val elements = window.HTMLElement.prototype
    if js.isUndefined(elements.showPopover) then {
      elements.updateDynamic("showPopover")(((_: js.Dynamic) => ()): js.ThisFunction0[js.Dynamic, Unit])
      elements.updateDynamic("hidePopover")(((self: js.Dynamic) => {
        val event = js.Dynamic.newInstance(window.Event)("toggle")
        event.updateDynamic("newState")("closed")
        self.dispatchEvent(event)
        ()
      }): js.ThisFunction0[js.Dynamic, Unit])
    }
    val dialogs = window.HTMLDialogElement.prototype
    if js.isUndefined(dialogs.showModal) then {
      dialogs.updateDynamic("showModal")(((self: js.Dynamic) => self.setAttribute("open", "")): js.ThisFunction0[js.Dynamic, Unit])
      dialogs.updateDynamic("close")(((self: js.Dynamic) => self.removeAttribute("open")): js.ThisFunction0[js.Dynamic, Unit])
    }
  }

  private final class NoLayoutResizeObserver(callback: js.Any) extends js.Object {
    def observe(target: js.Any): Unit = ()

    def unobserve(target: js.Any): Unit = ()

    def disconnect(): Unit = ()
  }
}
