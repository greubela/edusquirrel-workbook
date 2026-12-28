package it.evadid.homepage.webElements.basic

import it.evadid.core.util.browser.Polling.pollUntil
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import scala.concurrent.duration.DurationInt
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js.timers.setTimeout

class PlaybackSpec extends EditorDomSuite {
  private given ExecutionContext = scala.scalajs.concurrent.JSExecutionContext.queue

  private def after(millis: Int): Future[Unit] = {
    val done = Promise[Unit]()
    setTimeout(millis)(done.success(()))
    done.future
  }

  /** Counts up to 3 while playing; `playing` mirrors the playback's state. */
  private final class Fixture {
    val count = Var(0)
    val locked = Var(false)
    val playback = Playback[Int](count.signal, Val(5.millis), current => {
      count.set(current + 1)
      current + 1 < 3
    }, locked.signal)
    val playing = Var(false)
    val element = div(playback.binder, playback.playing --> playing.writer)
  }

  test("playing steps until the owner reports the end, then pauses; unmounting and locking pause it") {
    val atEnd = Fixture()
    val closeEnd = mount(atEnd.element)
    atEnd.playback.play()
    val unmounted = Fixture()
    val closeUnmounted = mount(unmounted.element)
    unmounted.playback.play()
    closeUnmounted()
    val locked = Fixture()
    mount(locked.element)
    locked.playback.play()
    locked.locked.set(true)
    for {
      _ <- pollUntil(!atEnd.playing.now(), "pauses at the end")
      _ <- after(50)
    } yield {
      closeEnd()
      assertEquals(atEnd.count.now(), 3, "steps to the end and no further")
      assertEquals(unmounted.count.now(), 0, "no step once unmounted")
      assertEquals(locked.count.now(), 0, "no step while locked")
      assert(!locked.playing.now(), "locking pauses it")
    }
  }
}
