package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.{HtmlAppElement, UiDomSuite}
import org.scalajs.dom
import scala.scalajs.js

class HtmlTabbedElementSpec extends UiDomSuite {
  /** A tab whose content records its creations and mounts. */
  private final class Recording(val tabKey: String, created: Var[Vector[String]], mountedTabs: Var[Set[String]]) extends HtmlTabElement[String] {
    override def caption(context: String): Signal[String] = Val(s"$context $tabKey")
    override def icon: UiIcons.Icon = UiIcons.task
    override def content(context: String): HtmlAppElement = {
      created.update(_ :+ tabKey)
      HtmlAppElement(div(dataAttr("spec-content") := tabKey,
        onMountCallback(_ => mountedTabs.update(_ + tabKey)), onUnmountCallback(_ => mountedTabs.update(_ - tabKey))))
    }
  }

  private class Fixture {
    val created = Var(Vector.empty[String])
    val mountedTabs = Var(Set.empty[String])
    val tabs = Seq("first", "second", "third").map(Recording(_, created, mountedTabs))
    val tabbed = HtmlTabbedElement.selectable(tabs, "Tab", Val("Spec tabs"))
  }

  private def tabNamed(root: dom.Element, name: String): dom.Element = one(root, s"[role=tab][aria-label='Tab $name']")

  private def press(element: dom.Element, key: String): Unit =
    element.dispatchEvent(js.Dynamic.newInstance(dom.window.asInstanceOf[js.Dynamic].KeyboardEvent)(
      "keydown", js.Dynamic.literal(key = key, bubbles = true)).asInstanceOf[dom.Event])

  test("only the selected tab's content exists; selecting another replaces it") {
    val f = new Fixture
    mounted(f.tabbed.getDomElement()) { root =>
      assertEquals(f.created.now(), Vector("first"))
      assertEquals(f.mountedTabs.now(), Set("first"))
      assertEquals(tabNamed(root, "first").getAttribute("aria-selected"), "true")
      assertEquals(all(root, "[role=tab]").map(tab => (tab.querySelector("svg.ui-icon") != null, tab.querySelector(".html-tabs__caption").textContent)),
        List(true -> "Tab first", true -> "Tab second", true -> "Tab third"), "every tab shows its inline icon and caption")
      assertEquals(one(root, "[role=tabpanel]").getAttribute("aria-labelledby"), tabNamed(root, "first").id)
      click(tabNamed(root, "third"))
      assertEquals(f.created.now(), Vector("first", "third"))
      assertEquals(f.mountedTabs.now(), Set("third"))
      assertEquals(all(root, "[data-spec-content]").map(_.getAttribute("data-spec-content")), List("third"))
      assertEquals(tabNamed(root, "first").getAttribute("aria-selected"), "false")
    }
    assertEquals(f.mountedTabs.now(), Set.empty[String])
  }

  test("content is created once per selection and shared with other observers") {
    val f = new Fixture
    val seen = Var(Vector.empty[Option[HtmlAppElement]])
    mounted(div(f.tabbed.getDomElement(), f.tabbed.selectedContent --> (content => seen.update(_ :+ content)))) { root =>
      click(tabNamed(root, "second"))
      assertEquals(f.created.now(), Vector("first", "second"))
      assertEquals(seen.now().size, 2)
    }
  }

  test("arrow keys, Home and End move the tab stop without selecting") {
    val f = new Fixture
    mounted(f.tabbed.getDomElement()) { root =>
      assertEquals(one(root, "[role=tablist]").getAttribute("aria-label"), "Spec tabs")
      assertEquals(all(root, "[role=tab]").map(_.getAttribute("tabindex")), List("0", "-1", "-1"))
      press(tabNamed(root, "first"), "ArrowLeft")
      assertEquals(dom.document.activeElement.getAttribute("aria-label"), "Tab third")
      assertEquals(all(root, "[role=tab]").map(_.getAttribute("tabindex")), List("-1", "-1", "0"))
      press(tabNamed(root, "third"), "Home")
      assertEquals(dom.document.activeElement.getAttribute("aria-label"), "Tab first")
      press(tabNamed(root, "first"), "End")
      assertEquals(dom.document.activeElement.getAttribute("aria-label"), "Tab third")
      assertEquals(f.created.now(), Vector("first"))
      assertEquals(tabNamed(root, "first").getAttribute("aria-selected"), "true")
    }
  }

  test("an owner-controlled selection marks unavailable tabs and prepares them on focus") {
    val created = Var(Vector.empty[String])
    val mountedTabs = Var(Set.empty[String])
    val tabs = Seq("ready", "blocked").map(Recording(_, created, mountedTabs))
    val chosen = Var(Option.empty[Recording])
    val prepared = Var(Vector.empty[String])
    val tabbed = HtmlTabbedElement[String, Recording](Val(tabs), "Tab", chosen.signal, tab => if tab.tabKey == "ready" then chosen.set(Some(tab)),
      Val("Owned"), unavailable = tab => Val(Option.when(tab.tabKey == "blocked")("Not possible")),
      prepare = tab => prepared.update(_ :+ tab.tabKey), placeholder = () => div(cls := "spec-placeholder"))
    mounted(tabbed.getDomElement()) { root =>
      assert(root.querySelector(".spec-placeholder") != null, "nothing is selected yet")
      val blocked = tabNamed(root, "blocked")
      assertEquals(blocked.getAttribute("aria-disabled"), "true")
      assertEquals(blocked.getAttribute("title"), "Not possible")
      assertEquals(tabNamed(root, "ready").getAttribute("aria-disabled"), "false")
      blocked.asInstanceOf[dom.html.Element].focus()
      assertEquals(prepared.now(), Vector("blocked"))
      click(blocked)
      assertEquals(created.now(), Vector.empty[String])
      click(tabNamed(root, "ready"))
      assertEquals(created.now(), Vector("ready"))
      assert(root.querySelector(".spec-placeholder") == null)
    }
  }
}
