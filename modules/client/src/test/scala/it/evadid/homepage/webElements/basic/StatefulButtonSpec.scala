package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.UiDomSuite

class StatefulButtonSpec extends UiDomSuite {
  test("the button follows its state: clickable when enabled and not loading, busy with the loading icon while loading") {
    val state = Var(ButtonState(Some("check")))
    val presses = Var(0)
    val button = StatefulButton[String](state.signal, name => span(dataAttr("icon") := name), () => span(dataAttr("icon") := "loading"),
      () => presses.update(_ + 1), span("Check"))
    mounted(button.getDomElement()) { root =>
      def icons = all(root, "[data-icon]").map(_.getAttribute("data-icon"))
      assertEquals(icons, List("check"))
      click(root)
      assertEquals(presses.now(), 1)

      state.set(ButtonState(Some("check"), loading = true))
      assertEquals(root.getAttribute("aria-busy"), "true")
      assert(isDisabled(root))
      assertEquals(icons, List("loading"))
      click(root)
      assertEquals(presses.now(), 1, "a loading button takes no click")

      state.set(ButtonState(None, enabled = false))
      assertEquals(root.getAttribute("aria-busy"), "false")
      assert(isDisabled(root))
      assertEquals(icons, Nil)
      click(root)
      assertEquals(presses.now(), 1, "a disabled button takes no click")
    }
  }
}
