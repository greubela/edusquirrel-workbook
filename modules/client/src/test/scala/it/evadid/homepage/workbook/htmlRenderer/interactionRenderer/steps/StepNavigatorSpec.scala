package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import it.evadid.core.datastructures.language.LanguageMapContentId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.player.PlayerConfig
import it.evadid.homepage.webElements.basic.StepPlayer
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import org.scalajs.dom
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.concurrent.{Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.timers.setTimeout

class StepNavigatorSpec extends EditorDomSuite {
  private def text(id: LanguageMapContentId): Signal[String] = Val(if id.entryKey == "stepnavigator-position" then "Step _ of _" else id.entryKey)

  private final class Fixture(initialTotal: Int) {
    val total = Var(initialTotal)
    val player = StepPlayer.keepingPosition(total.signal, Val(PlayerConfig(interval = 10.millis)))
    val shown = Var(-1)
    val element = div(StepNavigator(player, text).element, player.position --> shown.writer)

    def root: dom.Element = element.ref.firstElementChild

    def button(key: String): dom.HTMLButtonElement = root.querySelector(s"button[title='$key']").asInstanceOf[dom.HTMLButtonElement]

    def position: String = root.querySelector(".step-navigator__position").textContent

    def key(name: String): Unit = root.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.KeyboardEvent)(
      "keydown", js.Dynamic.literal(key = name, bubbles = true)).asInstanceOf[dom.Event])
  }

  test("starts at step 0 and moves with the buttons, disabling them at the ends") {
    val fixture = Fixture(3)
    val close = mount(fixture.element)
    try {
      assertEquals((fixture.shown.now(), fixture.position), (0, "0 / 3"))
      fixture.button("stepnavigator-last").click()
      assertEquals((fixture.shown.now(), fixture.position), (3, "3 / 3"))
      assert(fixture.button("stepnavigator-next").disabled && fixture.button("stepnavigator-last").disabled)
      fixture.button("stepnavigator-previous").click()
      assertEquals(fixture.shown.now(), 2)
      fixture.button("stepnavigator-first").click()
      assertEquals((fixture.shown.now(), fixture.position), (0, "0 / 3"))
      assert(fixture.button("stepnavigator-first").disabled && fixture.button("stepnavigator-previous").disabled && !fixture.button("stepnavigator-next").disabled)
      fixture.button("stepnavigator-next").click()
      assertEquals(fixture.shown.now(), 1)
      fixture.button("stepnavigator-last").click()
      assertEquals(fixture.shown.now(), 3)
    } finally close()
  }

  test("arrow keys, Home and End move within the bounds; the range input selects a step") {
    val fixture = Fixture(4)
    val close = mount(fixture.element)
    try {
      fixture.key("End")
      fixture.key("ArrowRight")
      assertEquals(fixture.shown.now(), 4, "cannot move beyond the last step")
      fixture.key("Home")
      fixture.key("ArrowLeft")
      assertEquals(fixture.shown.now(), 0)
      fixture.key("ArrowRight")
      assertEquals(fixture.shown.now(), 1)
      fixture.key("End")
      assertEquals(fixture.shown.now(), 4)
      val range = fixture.root.querySelector("input[type='range']").asInstanceOf[dom.HTMLInputElement]
      assertEquals((range.max, range.getAttribute("aria-label")), ("4", "Step 4 of 4"))
      range.value = "2"
      range.dispatchEvent(js.Dynamic.newInstance(js.Dynamic.global.window.Event)("input", js.Dynamic.literal(bubbles = true)).asInstanceOf[dom.Event])
      assertEquals(fixture.shown.now(), 2)
    } finally close()
  }

  test("a new execution starts again at step 0, and an empty one shows the initial state") {
    val fixture = Fixture(5)
    val close = mount(fixture.element)
    try {
      fixture.button("stepnavigator-last").click()
      fixture.total.set(7)
      assertEquals((fixture.shown.now(), fixture.position), (0, "0 / 7"))
      fixture.total.set(0)
      assertEquals(fixture.shown.now(), 0)
      assert(fixture.button("stepnavigator-previous").disabled && fixture.button("stepnavigator-next").disabled)
    } finally close()
  }

  private def after(time: FiniteDuration): Future[Unit] = {
    val done = Promise[Unit]()
    setTimeout(time)(done.success(()))
    done.future
  }

  test("play advances to the last step and stops there; from the end it starts over; navigating pauses it") {
    given scala.concurrent.ExecutionContext = scala.scalajs.concurrent.JSExecutionContext.queue

    val fixture = Fixture(3)
    val close = mount(fixture.element)

    def play = fixture.root.querySelector("button[aria-pressed]").asInstanceOf[dom.HTMLButtonElement]

    play.click()
    assertEquals(play.getAttribute("aria-pressed"), "true")
    (for {
      _ <- after(150.millis)
      _ = assertEquals(fixture.shown.now(), 3)
      _ = assertEquals(play.getAttribute("aria-pressed"), "false", "stops at the last step")
      _ = play.click()
      _ = assertEquals(fixture.shown.now(), 0, "starts over from the last step")
      _ = fixture.key("Home")
      _ <- after(80.millis)
      _ = assertEquals(play.getAttribute("aria-pressed"), "false", "navigating pauses")
      _ = assertEquals(fixture.shown.now(), 0)
    } yield ()).andThen(_ => close())
  }
}
