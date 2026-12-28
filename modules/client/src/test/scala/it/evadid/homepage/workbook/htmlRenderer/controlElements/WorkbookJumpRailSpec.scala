package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.elements.structure.WorkbookLevel
import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.htmlRenderer.controlElements.WorkbookJumpRail.{Direction, Place, Target}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import org.scalajs.dom

import scala.concurrent.Promise
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

class WorkbookJumpRailSpec extends UiDomSuite {
  private def section(id: String, tasks: String*) =
    WorkbookSection(ElementId(id), WorkbookSectionMetadata(LanguageMapContentId(s"ui/$id")), tasks.map(task => TextInteraction(ElementId(task))))

  private val first = section("jump-first", "jump-a", "jump-b")
  private val second = section("jump-second", "jump-c", "jump-d")
  private val workbook = Workbook(WorkbookId("ui/jump-rail"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("ui/title"),
    LanguageConfig(Seq(AppLanguage.English))), Seq(first, second))
  private val tasks = workbook.partsInReadingOrder(WorkbookLevel.default).map((section, part) => Target(section, part.element))

  test("the previous and the next task follow reading order across sections, from a task or from before one") {
    def ids(place: Place) =
      Direction.values.toSeq.map(direction => WorkbookJumpRail.neighbour(tasks, place, direction).map(_.element.elementId))

    assertEquals(ids(Place(1, onTask = true)), Seq(Some(ElementId("jump-a")), Some(ElementId("jump-c"))))
    assertEquals(ids(Place(2, onTask = false)), Seq(Some(ElementId("jump-b")), Some(ElementId("jump-c"))))
    assertEquals(ids(Place(0, onTask = true)), Seq(None, Some(ElementId("jump-b"))))
    assertEquals(ids(Place(3, onTask = true)), Seq(Some(ElementId("jump-c")), None))
    assertEquals(ids(Place(4, onTask = false)), Seq(Some(ElementId("jump-d")), None))
  }

  test("Alt+↑ goes to the previous task, here in the section before, unless the keys belong to a field or an editor") {
    val control = pageInfo.workbookNavigationControl
    control.changeWorkbook(Some(AllWorkbookInfo(workbook, WorkbookConfig(Some(second)), Map.empty)))

    def active = pageInfo.signals.activeSection.now().map(_.elementId)

    def press(target: dom.EventTarget): Unit = target.dispatchEvent(js.Dynamic.newInstance(EditorDomSuite.window.KeyboardEvent)("keydown",
      js.Dynamic.literal(key = Direction.Previous.key, altKey = true, bubbles = true)).asInstanceOf[dom.Event])

    mountedAsync(div(WorkbookJumpRail(pageInfo, workbook).getDomElement(), input(), textArea(),
      div(contentEditable := true, span()), canvasTag())) { root =>
      Seq("input", "textarea", "[contenteditable] span", "canvas").foreach { selector =>
        press(one(root, selector))
        assertEquals(active, Some(second.elementId), selector)
      }
      press(dom.document.body)
      assertEquals(active, Some(first.elementId))
      // The page scrolls in the next animation frame, which runs before this one.
      val scrolled = Promise[Unit]()
      dom.window.requestAnimationFrame(_ => scrolled.success(()))
      scrolled.future
    }.andThen(_ => control.changeWorkbook(None))
  }
}
