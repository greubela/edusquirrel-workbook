package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.airstream.core.AirstreamError
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.workbook.content.DigitalWorkbookCatalog
import it.evadid.workbook.content.test.CreateTestWorkbook
import scala.scalajs.js
import scala.util.Try

/** Every section of every catalogue workbook mounts as the page shows it, opened in the page's own state:
  * every element mounts content, none falls back to a placeholder, and mounting raises no error.
  */
class WorkbookRenderingSpec extends EditorDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals ++ List("HTMLElement", "HTMLDivElement",
    "HTMLSpanElement", "HTMLCanvasElement", "HTMLImageElement", "HTMLAnchorElement", "SVGElement", "Text", "Event",
    "MouseEvent", "KeyboardEvent", "CustomEvent", "DOMParser", "XMLSerializer", "MutationObserver", "getComputedStyle",
    "localStorage", "sessionStorage")

  private val factories = DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory)) :+
    ("design" -> (() => CreateTestWorkbook()))
  private val placeholders = List("Cannot render Element", "cannot yet render")

  // jsdom has no 2D canvas; previews that draw (evacuationFlow's graph, compression's pixel images) get a context whose settings
  // keep their values, whose pixel buffers are blank and whose other methods draw nothing.
  private val canvasPrototype = EditorDomSuite.window.HTMLCanvasElement.prototype
  private val savedGetContext = js.Object.getOwnPropertyDescriptor(canvasPrototype.asInstanceOf[js.Object], "getContext")
  private val blankPixels: js.Function2[Double, Double, js.Dynamic] = (width, height) =>
    js.Dynamic.literal(width = width, height = height, data = new js.typedarray.Uint8ClampedArray((width * height * 4).toInt))
  private val drawingNothing: js.Dynamic = js.Dynamic.newInstance(js.Dynamic.global.Proxy)(
    js.Dynamic.literal(lineWidth = 1, globalAlpha = 1, font = "", textAlign = "", fillStyle = "", strokeStyle = "",
      createImageData = blankPixels, getImageData = ((_: Double, _: Double, width: Double, height: Double) => blankPixels(width, height)): js.Function4[Double, Double, Double, Double, js.Dynamic]),
    js.Dynamic.literal(get = ((target: js.Dynamic, name: js.Any) =>
      if js.Object.hasProperty(target.asInstanceOf[js.Object], name.toString) then target.selectDynamic(name.toString)
      else ((_: js.Any) => js.Dynamic.literal(width = 0)): js.Function1[js.Any, js.Dynamic]): js.Function2[js.Dynamic, js.Any, js.Any]))

  override def beforeAll(): Unit = {
    super.beforeAll()
    canvasPrototype.updateDynamic("getContext")(((_: js.Any) => drawingNothing): js.Function1[js.Any, js.Dynamic])
  }

  override def afterAll(): Unit = {
    if js.isUndefined(savedGetContext) then js.special.delete(canvasPrototype, "getContext")
    else js.Object.defineProperty(canvasPrototype.asInstanceOf[js.Object], "getContext", savedGetContext)
    super.afterAll()
  }

  factories.foreach { (name, factory) =>
    test(s"$name: every section renders all of its elements") {
      val control = HtmlFullWorkbookApp.fullInfo.workbookNavigationControl
      control.changeWorkbook(factory())
      val workbook = HtmlFullWorkbookApp.fullInfo.current.workbookInfo.getOrElse(fail("the workbook did not open")).loadedWorkbook
      val current = Var("")
      val errors = Var(List.empty[String])

      def report(message: String): Unit = errors.update(_ :+ s"${current.now()}: ${message.take(300)}")

      val record: Throwable => Unit = error => report(String.valueOf(error))
      AirstreamError.registerUnhandledErrorCallback(record)
      try workbook.sections.foreach { section =>
        section.sectionContent.foreach { element =>
          current.set(s"${section.elementId}/${element.elementId}")
          Try(HtmlRenderFactory.render(pageInfo, element).getDomElement()).fold(error => report(String.valueOf(error)), { root =>
            val unmount = mount(div(root))
            val text = root.ref.textContent
            if root.ref.childNodes.length == 0 && root.ref.textContent.trim.isEmpty then report("renders no content")
            placeholders.find(text.contains).foreach(placeholder => report(text.substring(text.indexOf(placeholder))))
            unmount()
          })
        }
      } finally {
        AirstreamError.unregisterUnhandledErrorCallback(record)
        control.changeWorkbook(None)
      }
      assertEquals(errors.now(), Nil, s"${workbook.workbookId}: ${workbook.sections.size} sections")
    }
  }
}
