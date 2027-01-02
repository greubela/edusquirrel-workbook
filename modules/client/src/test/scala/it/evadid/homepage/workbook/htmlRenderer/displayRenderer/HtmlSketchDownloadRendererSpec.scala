package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.display.SketchDownload
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget
import org.scalajs.dom

class HtmlSketchDownloadRendererSpec extends EditorDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals :+ "Event"

  test("a sketch with a syntax error is not saved, and the reason stands beside the button") {
    val line = TurtleGraphic(Seq(TurtleCommand.Forward(20.0)))
    val exercise = ProgrammingExercise.recreateTurtleShape(ElementId("source"), ProgrammingState.fromRaw("print(1)\n", Python), ShapeTarget.Drawing(line))
    val download = SketchDownload(ElementId("sketch"), LanguageMapContentId("ui/sketch"), "sketch",
      SketchDownload.Source.Reference("void setup() {\n  int x = = 1;\n}\n\nvoid loop() {\n}\n", exercise.elementId))
    inOpenWorkbook(exercise, download) {
      val view = HtmlSketchDownloadRenderer.renderWorkbookElement(pageInfo, download).getDomElement()
      val close = mount(view)
      try {
        def note = dom.document.querySelector(".download-btn-wrapper [role=alert]")
        assert(note.hasAttribute("hidden"))
        // The part is not solved, so the button is disabled: only an event sent to it directly reaches it.
        dom.document.querySelector(".download-btn-wrapper button").dispatchEvent(new dom.Event("click"))
        assert(!note.hasAttribute("hidden") && note.textContent.nonEmpty, note.outerHTML)
      } finally close()
    }
  }
}
