package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.{AppLanguage, LanguageConfig, LanguageMapContentId}
import it.evadid.homepage.control.singletons.HtmlFullWorkbookApp.fullInfo
import it.evadid.homepage.webElements.UiDomSuite
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.elements.structure.{ExerciseContainer, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import org.scalajs.dom

import scala.concurrent.{Future, Promise}

class SectionMenuSpec extends UiDomSuite {
  private val task = ExerciseContainer(ElementId("ui-tower-task"), LanguageMapContentId("ui/tower-task"), Seq(TextInteraction(ElementId("ui-tower-answer"))))
  private val sections = Seq("intro" -> Seq.empty, "tower" -> Seq(task)).map((id, content) =>
    WorkbookSection(ElementId(id), WorkbookSectionMetadata(LanguageMapContentId(s"ui/$id")), content))
  private val workbook = AllWorkbookInfo(Workbook(WorkbookId("ui/sections"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("ui/title"),
    LanguageConfig(Seq(AppLanguage.English))), sections), WorkbookConfig(sections.headOption), Map.empty)

  /** A jump reveals its target in the next animation frame ([[WorkbookJumpRail.show]]): a test ends after it, while the
    * suite's document is still there.
    */
  private def afterJumps(): Future[Unit] = {
    val framed = Promise[Unit]()
    dom.window.requestAnimationFrame(_ => framed.success(()))
    framed.future
  }

  test("the menu shows the current section's number; each section is a button named by its number and title, each task a button named by its title; both make their section current") {
    val control = fullInfo.workbookNavigationControl
    control.changeWorkbook(Some(workbook))
    try mounted(SectionMenu(fullInfo, workbook.loadedWorkbook).element.get) { root =>
      def face = one(root, ".section-menu__number").textContent

      val buttons = all(root, "button[aria-current]")
      buttons.zip(Seq("ui/intro", "ui/tower")).zipWithIndex.foreach { case ((button, title), nr) =>
        val name = button.getAttribute("aria-label")
        assert(name.startsWith(s"$nr ") && name.contains(loadingText(title)), name)
      }
      val points = all(root, "button.section-task")
      assertEquals(points.map(_.getAttribute("aria-label").endsWith(loadingText("ui/tower-task"))), List(true))

      def current = buttons.map(_.getAttribute("aria-current"))

      assertEquals(current, List("step", "false"))
      assertEquals(face, "0")
      click(points.head)
      assertEquals(fullInfo.homepageInfoNow().workbookInfo.flatMap(_.config.activeSection).map(_.sectionId), Some(ElementId("tower")))
      assertEquals(current, List("false", "step"))
      assertEquals(face, "1")
      click(buttons.head)
      assertEquals(current, List("step", "false"))
    }
    finally control.changeWorkbook(None)
    afterJumps()
  }

  test("the header's path makes a section current and collapses through its toggle, which the page remembers") {
    val control = fullInfo.workbookNavigationControl
    control.changeWorkbook(Some(workbook))
    try mounted(SectionPath(fullInfo, workbook.loadedWorkbook).element.get) { root =>
      val buttons = all(root, "button[aria-current]")

      def current = buttons.map(_.getAttribute("aria-current"))

      assertEquals(current, List("step", "false"))
      click(buttons(1))
      assertEquals(current, List("false", "step"))

      val toggle = one(root, "button[aria-expanded]")

      def path = one(root, "nav")

      assert(!path.hasAttribute("hidden"))
      click(toggle)
      assert(path.hasAttribute("hidden"))
      assert(fullInfo.homepageInfoNow().displayInfo.sectionPathCollapsed)
      click(toggle)
      assert(!path.hasAttribute("hidden"))
    }
    finally control.changeWorkbook(None)
    afterJumps()
  }
}
