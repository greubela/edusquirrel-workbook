package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite

import scala.scalajs.js

class CollapsibleSpec extends UiDomSuite {
  test("the header collapses and expands its body and announces the state") {
    val section = Collapsible()
    mounted(section.section(span("Title"), p("Body"))) { root =>
      val header = one(root, "button.collapsible__header")
      val body = one(root, ".collapsible__body")
      assertEquals(header.getAttribute("aria-expanded"), "true")
      assertEquals(header.getAttribute("aria-controls"), body.id)
      assert(header.querySelector(".collapsible__chevron.ui-icon") != null, "the header shows the shared chevron")
      click(header)
      assertEquals(header.getAttribute("aria-expanded"), "false")
      assert(body.hasAttribute("hidden"))
      click(header)
      assert(!body.hasAttribute("hidden"))
    }
  }

  test("a toggle and the owner's state switch the same section") {
    val state = Var(false)
    val section = new Collapsible(state.signal, state.set)
    mounted(div(section.toggle(span("Details")), section.body(p("More")))) { root =>
      val toggle = one(root, "button[aria-expanded]")
      assert(one(root, ".collapsible__body").hasAttribute("hidden"))
      click(toggle)
      assertEquals(state.now(), true)
      state.set(false)
      assertEquals(toggle.getAttribute("aria-expanded"), "false")
      assertEquals(toggle.textContent, "Details")
    }
  }

  test("every icon has its file in resources/icons") {
    val fs = js.Dynamic.global.selectDynamic("require")("fs")
    UiIcon.values.foreach(icon => assert(fs.existsSync(s"resources/icons/${icon.file}.svg").asInstanceOf[Boolean], icon.file))
  }
}
