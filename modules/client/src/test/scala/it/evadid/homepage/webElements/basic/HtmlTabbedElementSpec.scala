package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.{HtmlAppElement, UiDomSuite}
import org.scalajs.dom
import scala.scalajs.js

class HtmlTabbedElementSpec extends UiDomSuite {
  /** A tab whose content records its creations and mounts. */
  private final class Recording(val tabKey: String, created: Var[Vector[String]], mountedTabs: Var[Set[String]]) extends HtmlTabElement[String] {
    override def caption(context: String): Signal[String] = Val(s"$context $tabKey")

    override def icon: UiIcon = UiIcon.Task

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

  test("an owner-controlled selection disables pending and blocked tabs with their reason and marks warned ones; disabled tabs cannot be chosen, a click on a pending one waits for it") {
    import HtmlTabbedElement.Availability
    val created = Var(Vector.empty[String])
    val mountedTabs = Var(Set.empty[String])
    val tabs = Seq("ready", "warned", "blocked").map(Recording(_, created, mountedTabs))
    val chosen = Var(Option.empty[Recording])
    val requested = Var(Vector.empty[String])
    val blockedState = Var[Availability](Availability.Pending("Checking"))
    val tabbed = HtmlTabbedElement[String, Recording](Val(tabs), "Tab", chosen.signal, tab => {
      requested.update(_ :+ tab.tabKey);
      chosen.set(Some(tab))
    },
      Val("Owned"), availability = tab => tab.tabKey match {
        case "warned" => Val(Availability.Warned("Changes:\n• a loop"))
        case "blocked" => blockedState.signal
        case _ => Val(Availability.Available)
      }, placeholder = () => div(cls := "spec-placeholder"))
    mounted(tabbed.getDomElement()) { root =>
      assert(root.querySelector(".spec-placeholder") != null, "nothing is selected yet")
      val blocked = tabNamed(root, "blocked")
      assertEquals(blocked.getAttribute("aria-disabled"), "true")
      assertEquals(blocked.querySelector(".availability-explanation").textContent, "Checking")
      click(blocked)
      assertEquals(requested.now(), Vector.empty[String], "a disabled tab is not selected")
      blockedState.set(Availability.Disabled("Not possible"))
      assertEquals(blocked.querySelector(".availability-explanation").textContent, "Not possible")
      val ready = tabNamed(root, "ready")
      assertEquals(ready.getAttribute("aria-disabled"), "false")
      val warned = tabNamed(root, "warned")
      assertEquals(warned.getAttribute("aria-disabled"), "false")
      assert(warned.querySelector(".availability-sign--warning") != null)
      assertEquals(warned.querySelector(".availability-explanation").textContent, "Changes:\n• a loop")
      assertEquals(warned.getAttribute("aria-describedby"), warned.querySelector(".availability-explanation").id)
      click(warned)
      assertEquals(created.now(), Vector("warned"))
      click(ready)
      assertEquals(created.now(), Vector("warned", "ready"))
      blockedState.set(Availability.Available)
      assertEquals(requested.now(), Vector("warned", "ready"), "a click while pending is dropped once the tab is disabled")
      // A click while pending selects the tab once it is selectable, unless another tab was clicked meanwhile.
      blockedState.set(Availability.Pending("Checking"))
      click(blocked)
      assertEquals(requested.now(), Vector("warned", "ready"), "a pending tab is not selected yet")
      blockedState.set(Availability.Available)
      assertEquals(requested.now(), Vector("warned", "ready", "blocked"))
      assert(root.querySelector(".spec-placeholder") == null)
      blockedState.set(Availability.Pending("Checking"))
      click(blocked)
      click(ready)
      blockedState.set(Availability.Available)
      assertEquals(requested.now(), Vector("warned", "ready", "blocked", "ready"))
    }
  }
}
