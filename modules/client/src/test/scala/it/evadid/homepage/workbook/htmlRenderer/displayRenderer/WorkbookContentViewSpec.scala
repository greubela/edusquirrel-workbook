package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, Java, Python}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import it.evadid.core.datastructures.language.LanguageMapContent.{Code, Image, Text, TextFormat}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent, WorkbookContent}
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
    shown(Image("data:image/png;base64,iVBORw0KGgo=")) { view =>
      assert(view.querySelector(".workbook-image") != null, view.innerHTML)
      assertEquals(view.querySelectorAll(".instruction-content").length, 0)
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
    shownContent(WorkbookContent.ProgramContent(WorkbookContent(LanguageMap.universal[HumanLanguage](Text("Program 1", TextFormat.Plain))), program)) { view =>
      assertEquals(view.querySelector(".workbook-content__label").textContent, "Program 1")
      assert(view.querySelector(".code-view") != null, view.innerHTML)
    }
  }
}
