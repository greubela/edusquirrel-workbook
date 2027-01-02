package it.evadid.homepage.webElements.editor.code.snap

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, German, HumanLanguage}
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.vm.blocks.snap.SnapBlockImage
import it.evadid.workbook.interactions.programming.forms.{ProgramFormCommands, ProgramForms}
import org.scalajs.dom

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

class SnapBlocksViewSpec extends EditorDomSuite {
  private val project = Var(Option("<project/>"))
  private val language = Var[HumanLanguage](English)
  /** What was drawn, in order. A project named `broken` cannot be. */
  private val requests = Var(Vector.empty[ProgramFormCommands.BlockImageRequest])

  override def beforeEach(context: BeforeEach): Unit = {
    super.beforeEach(context)
    Var.set(project -> Some("<project/>"), language -> English, requests -> Vector.empty)
  }

  private def view(reservedHeight: Option[Double] = None): SnapBlocksView = SnapBlocksView(project.signal, language.signal,
    ProgramForms(ProgramFormCommands.blockImage.toLocalExecutionClient { (request, _) =>
      requests.update(_ :+ request)
      if request.projectXml == "broken" then Future.failed(IllegalStateException("no blocks here"))
      else Future(SnapBlockImage(s"<svg>${request.projectXml}</svg>", width = 40, height = 30))
    }), reservedHeight)

  private def image(view: Element): Option[dom.Element] = Option(view.ref.querySelector("img"))

  test("a project's image keeps its place while the same project is given again, and follows its language") {
    val shown = view().getDomElement()
    val close = mount(shown)
    pollUntil(image(shown).nonEmpty, "the image shows on its turn").flatMap { _ =>
      val first = image(shown)
      assertEquals(first.map(_.getAttribute("height")), Some("30"))
      project.set(Some("<project/>"))
      assertEquals(image(shown), first)
      language.set(German)
      assertEquals(image(shown), first, "the last image stays until the next one is drawn")
      pollUntil(image(shown) != first, "the image in the new language shows")
    }.map(_ => assertEquals(requests.now().map(_.language), Vector(English, German))).andThen(_ => close())
  }

  test("only the latest project is drawn, and nothing once the view is gone") {
    val shown = view().getDomElement()
    val close = mount(shown)
    project.set(Some("<project name='second'/>"))
    pollUntil(image(shown).nonEmpty, "the image shows on its turn").flatMap { _ =>
      assertEquals(requests.now().map(_.projectXml), Vector("<project name='second'/>"))
      project.set(Some("<project name='third'/>"))
      close()
      val waited = scala.concurrent.Promise[Unit]()
      dom.window.setTimeout(() => waited.success(()), 20)
      waited.future
    }.map(_ => assertEquals(requests.now().size, 1))
  }

  test("a draft without blocks and a project that cannot be drawn say so, and a later project shows again") {
    val shown = view(reservedHeight = Some(200)).getDomElement()
    val close = mount(shown)

    def height = shown.ref.asInstanceOf[dom.html.Element].style.minHeight

    assertEquals(height, "200px", "the place is kept until something shows")
    pollUntil(image(shown).nonEmpty, "the image shows on its turn").flatMap { _ =>
      assertEquals(height, "")
      project.set(None)
      assertEquals(image(shown), None)
      assert(shown.ref.textContent.contains("unavailable for this draft"))
      project.set(Some("broken"))
      pollUntil(Option(shown.ref.querySelector("[role=alert]")).exists(_.textContent.contains("no blocks here")), "the reason shows")
    }.flatMap { _ =>
      project.set(Some("<project/>"))
      pollUntil(image(shown).nonEmpty && shown.ref.querySelector("[role=alert]") == null, "the image shows again")
    }.map(_ => ()).andThen(_ => close())
  }
}
