package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.player.{PlayerConfig, PlayerMove}
import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import scala.concurrent.ExecutionContext
import scala.concurrent.duration.DurationInt

class StepPlayerSpec extends EditorDomSuite {
  private given ExecutionContext = scala.scalajs.concurrent.JSExecutionContext.queue

  test("a position its caller owns changes only through the caller, and stays when there is something else to show") {
    val owned = Var(7)
    val last = Var(3)
    val asked = Var(Seq.empty[Int])
    val player = StepPlayer(owned.signal, last.signal, Observer(to => asked.update(_ :+ to)))
    val shown = Var(-1)
    val close = mount(div(player.binder, player.position --> shown.writer))
    try {
      assertEquals(shown.now(), 3, "within the last position")
      player.move.onNext(PlayerMove.Previous)
      assertEquals((asked.now(), shown.now()), (Seq(2), 3))
      last.set(9)
      assertEquals((asked.now(), shown.now()), (Seq(2), 7))
    } finally close()
  }

  test("with autoplay it plays once there is something to show, and with loop over again until it is paused") {
    val last = Var(0)
    val player = StepPlayer.keepingPosition(last.signal, Val(PlayerConfig(autoplay = true, loop = true, interval = 5.millis)))
    val shown = Var(Seq.empty[Int])
    val playing = Var(false)
    val close = mount(div(player.binder, player.position --> (position => shown.update(_ :+ position)), player.playing --> playing.writer))
    assert(!playing.now(), "a single position does not play")
    last.set(2)
    pollUntil(shown.now().startsWith(Seq(0, 1, 2, 0, 1)), "starts over").map { _ =>
      player.move.onNext(PlayerMove.Last)
      assertEquals((playing.now(), shown.now().last), (false, 2))
    }.andThen(_ => close())
  }
}
