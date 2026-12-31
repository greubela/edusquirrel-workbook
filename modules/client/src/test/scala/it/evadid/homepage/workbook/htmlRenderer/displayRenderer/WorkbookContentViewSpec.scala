package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.ShapeTarget

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.elements.{ContentView, DrawingSource, ProgramSource}
import com.raquo.airstream.ownership.ManualOwner
import it.evadid.vm.execution.turtle.TurtleCommand
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.vm.execution.turtle.TurtleGraphic
import it.evadid.workbook.sync.UpdateImportance

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, Python}
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.LanguageMapContent.{Code, Image, Text, TextFormat}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom

/** [[WorkbookContentView]] is the one content pipeline: each content kind is shown in its own way. */
class WorkbookContentViewSpec extends EditorDomSuite {
  override protected def jsdomGlobals: List[String] = super.jsdomGlobals ++ List("HTMLDivElement", "HTMLSpanElement",
    "HTMLImageElement", "SVGElement", "Text", "Event", "MouseEvent", "KeyboardEvent", "CustomEvent", "DOMParser",
    "MutationObserver", "getComputedStyle")

  /** The view of `content` for every language, mounted while `check` reads it. */
  private def shown(content: LanguageMapContent)(check: dom.Element => Unit): Unit =
    shownContent(WorkbookContent(LanguageMap.universal[HumanLanguage](content)))(check)

  private def shownContent(content: WorkbookContent)(check: dom.Element => Unit): Unit = {
    val view = WorkbookContentView(pageInfo, content)
    val close = mount(view)
    try check(view.ref) finally close()
  }

  test("plain text is shown literally") {
    shown(Text("**not bold**\n`x`", TextFormat.Plain)) { view =>
      assertEquals(view.textContent, "**not bold**\n`x`")
      assertEquals(view.querySelectorAll("strong, code").length, 0)
    }
  }

  test("Markdown keeps its blocks, so fenced code keeps its lines") {
    shown(Text("Some **bold** text\n\n```java\nint a;\nint b;\n```", TextFormat.Markdown)) { view =>
      assertEquals(view.querySelector(".markdown-content strong").textContent, "bold")
      assertEquals(view.querySelector("pre code.language-java").textContent, "int a;\nint b;\n")
    }
  }

  test("HTML is inserted as authored") {
    shown(Text("<em>Hi</em>", TextFormat.Html))(view => assertEquals(view.querySelector(".instruction-content em").textContent, "Hi"))
  }

  test("an image is shown as a workbook image") {
    shown(Image("data:image/png;base64,iVBORw0KGgo=", None, CopyrightInfo.unknownCopyrightInfo)) { view =>
      assert(view.querySelector(".workbook-image") != null, view.innerHTML)
      assertEquals(view.querySelectorAll(".instruction-content, figcaption").length, 0)
    }
  }

  test("an image shows its credit below its caption, linked to its source; only the caption names the image") {
    val copyright = CopyrightInfo(CopyrightInfo.CC_BY_SA_2, CopyrightInfo.AuthorNameInfo("Ada"), Some("https://example.org/tower"))
    shown(Image("data:image/png;base64,iVBORw0KGgo=", Some(Text("A tower", TextFormat.Plain)), copyright)) { view =>
      assertEquals(view.querySelector("figcaption [id]").textContent, "A tower")
      val link = view.querySelector(".workbook-image__credit a")
      assertEquals(link.textContent -> link.getAttribute("href"), "Ada, CC BY-SA 2.0" -> "https://example.org/tower")
    }
  }

  test("code is shown in a code view, without tabs for a single language") {
    shown(Code(Java, "class A {}")) { view =>
      assert(view.querySelector(".code-view") != null, view.innerHTML)
      assertEquals(view.querySelectorAll("[role=tab]").length, 0)
    }
  }

  test("a program is shown under its name in a code view") {
    val program = ProgrammingState.fromRaw("print(1)\n", Python)
    shownContent(WorkbookContent.DerivedContent(WorkbookContent(LanguageMap.universal[HumanLanguage](Text("Program 1", TextFormat.Plain))), ContentView.Program(ProgramSource.Fixed(program)))) { view =>
      assertEquals(view.querySelector(".workbook-content__label").textContent, "Program 1")
      assert(view.querySelector(".code-view") != null, view.innerHTML)
    }
  }

  test("derived content follows the answer of the exercise it refers to and shows the target of its grader") {
    val square = TurtleGraphic(Seq.fill(4)(Seq(TurtleCommand.Forward(20.0), TurtleCommand.Left(90.0))).flatten)
    val exercise = ProgrammingExercise.recreateTurtleShape(ElementId("source"), ProgrammingState.fromRaw("print(1)\n", Python), ShapeTarget.Drawing(square))
    inOpenWorkbook(exercise) {
      val sources = DerivedContentView.Sources(pageInfo)
      val owner = new ManualOwner
      val shown = sources.program(ProgramSource.AnswerOf(ElementId("source"))).map(_.state.observe(using owner))
      val answer = ProgrammingState.fromRaw("print(2)\n", Python)
      pageInfo.interactions.boundVar(exercise, UpdateImportance.MAJOR).set(answer)
      assertEquals(shown.map(_.now()), Some(answer))
      sources.drawing(DrawingSource.TargetOf(ElementId("source"), "source-grader")) match {
        case Some(DerivedContentView.ResolvedDrawing.Graphic(graphic, policy, entry)) =>
          assertEquals(graphic.value.map(_.get), Some(square))
          assertEquals((policy, entry), exercise.shapeGraders.headOption.map(grader => (grader.comparison, grader.entry)).get)
        case other => fail(s"expected the target graphic, got $other")
      }
      owner.killSubscriptions()
    }
  }
}
