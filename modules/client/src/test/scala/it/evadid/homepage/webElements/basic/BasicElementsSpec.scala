package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.{HtmlAppElement, UiDomSuite}
import org.scalajs.dom.html.Button

class BasicElementsSpec extends UiDomSuite {
  test("a dropdown menu lists its labels and items; choosing an item runs its action") {
    val chosen = Var(List.empty[String])
    val menu = HtmlDropdownMenu(Var(true), List(
      HtmlDropdownMenu.menuLabel(Val("Signed in as Ada")),
      HtmlDropdownMenu.menuLabel(pageInfo, "menu/heading"),
      HtmlDropdownMenu.menuItem(pageInfo, "menu/catalogue", _ => chosen.update(_ :+ "catalogue")),
      HtmlDropdownMenu.menuItem(pageInfo, LanguageMapContentId("menu/reset"), _ => chosen.update(_ :+ "reset")),
      HtmlDropdownMenu.menuItem(Val("Log out"))))
    mounted(menu.getDomElement()) { root =>
      assertEquals(root.getAttribute("role"), "menu")
      assertEquals(all(root, "[role=presentation]").map(_.textContent).head, "Signed in as Ada")
      assert(all(root, "[role=presentation]")(1).textContent.contains(loadingText("menu/heading")))
      val items = all(root, "[role=menuitem]")
      assertEquals(items.size, 3)
      click(items(1))
      click(items.head)
      click(items(2))
      assertEquals(chosen.now(), List("reset", "catalogue"), "an item without an action does nothing")
    }
  }

  test("buttons show their label or content, report clicks and hide while their state is invisible") {
    val visible = Var(true)
    val clicks = Var(0)
    val labeled = HtmlButtonElement.withTextLabel(pageInfo, LanguageMapContentId("basic/save"), _ => clicks.update(_ + 1),
      visible.signal.map(v => ButtonState(visible = v)))
    val icon = HtmlButtonElement.withSvgContent(svg.svg(svg.cls := "icon"), _ => clicks.update(_ + 10))
    mounted(div(labeled.getDomElement(), icon.getDomElement())) { root =>
      val List(save, svgButton) = all(root, "button"): @unchecked
      assert(save.textContent.contains(loadingText("basic/save")))
      click(save)
      click(svgButton)
      assertEquals(clicks.now(), 11)
      assertEquals(all(svgButton, "svg.icon").size, 1)
      visible.set(false)
      assertEquals(save.asInstanceOf[Button].style.visibility, "hidden")
    }
  }

  test("a button follows its state: clickable when enabled and not loading, busy with the loading icon while loading") {
    val state = Var(ButtonState(Some("check")))
    val presses = Var(0)
    val button = HtmlButtonElement[String](state.signal, name => span(dataAttr("icon") := name), Some(() => span(dataAttr("icon") := "loading")),
      _ => presses.update(_ + 1), span("Check"))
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

  test("a button's action sees the state changes it makes at once") {
    val answer = Var(0)
    val seen = Var(List.empty[Int])
    val button = HtmlButtonElement.withLabel(Val("Apply"), _ => {
      answer.set(1);
      seen.update(_ :+ answer.now())
    }, Val(ButtonState()))
    mounted(button.getDomElement()) { root =>
      click(root)
      assertEquals(seen.now(), List(1))
    }
  }

  test("wrapping a DOM element keeps it and closes on outside clicks by default") {
    val element = div("content")
    val app = HtmlAppElement(element)
    assert(app.getDomElement() eq element)
    assert(app.dismissOnOutsideClick)
  }
}
