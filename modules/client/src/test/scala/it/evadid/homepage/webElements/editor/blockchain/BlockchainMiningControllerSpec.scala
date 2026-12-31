package it.evadid.homepage.webElements.editor.blockchain

import com.raquo.airstream.state.Var
import it.evadid.workbook.interactions.blockchain.*
import munit.FunSuite
import scala.collection.mutable.Queue

class BlockchainMiningControllerSpec extends FunSuite {
  private class Scheduler {
    val pending = Queue.empty[() => Unit]

    def schedule(callback: () => Unit): Unit = pending.enqueue(callback)

    def tick(): Unit = pending.dequeue()()

    def drain(): Unit = {
      var ticks = 0
      while pending.nonEmpty && ticks < 100000 do {
        tick();
        ticks += 1
      }
      assert(pending.isEmpty, "mining must finish")
    }
  }

  test("mining yields between chunks and saves a discovered nonce") {
    val scheduler = new Scheduler
    val state = Var(TeachingChain(List(TeachingBlock("first"))))
    val c = new BlockchainMiningController(state, 1, scheduler.schedule, batchSize = 1)
    c.start(0)
    assertEquals(c.status.now().attempts, 0)
    scheduler.tick()
    assert(c.status.now().running)
    assertEquals(c.status.now().attempts, 1)
    scheduler.tick()
    assert(!c.status.now().running)
    assertEquals(c.status.now().message, "miningFound")
    assertEquals(c.status.now().attempts, 2)
    assertEquals(state.now().blocks.head.nonce, 1)
  }
  test("a search goes on over many chunks until a nonce fits") {
    val scheduler = new Scheduler
    val state = Var(TeachingChain(List(TeachingBlock("first"))))
    val c = new BlockchainMiningController(state, 2, scheduler.schedule, batchSize = 2)
    c.start(0);
    scheduler.drain()
    assertEquals(c.status.now().message, "miningFound")
    assert(c.status.now().attempts > 2, "the nonce lies beyond the first chunk")
    assert(state.now().proofs(2).head)
    assert(!c.status.now().running)
  }
  test("stop and fullscreen close prevent queued work from writing") {
    val scheduler = new Scheduler
    val initial = TeachingChain(List(TeachingBlock("first")))
    val state = Var(initial)
    val c = new BlockchainMiningController(state, 1, scheduler.schedule)
    c.start(0);
    c.cancel();
    scheduler.drain()
    assertEquals(state.now(), initial)
    assertEquals(c.status.now().attempts, 0)
    assertEquals(c.status.now().message, "miningStopped")
  }
  test("external edits or reset invalidate a queued snapshot") {
    val scheduler = new Scheduler
    val state = Var(TeachingChain(List(TeachingBlock("first"))))
    val c = new BlockchainMiningController(state, 1, scheduler.schedule)
    c.start(0)
    val changed = TeachingChain(List(TeachingBlock("edited", 9)))
    state.set(changed);
    scheduler.drain()
    assertEquals(state.now(), changed)
    assertEquals(c.status.now().message, "miningChanged")
    assertEquals(c.status.now().attempts, 0)
  }
  test("starting another job invalidates the previous job") {
    val scheduler = new Scheduler
    val state = Var(TeachingChain(List(TeachingBlock("first"), TeachingBlock("second"))))
    val c = new BlockchainMiningController(state, 1, scheduler.schedule)
    c.start(0);
    c.start(1);
    scheduler.drain()
    assertEquals(state.now().blocks.head.nonce, 0)
    assertEquals(c.status.now().message, "miningFound")
    assert(state.now().proofs(1)(1))
  }
  test("nonce exhaustion stops without wrapping or enqueuing another chunk") {
    val scheduler = new Scheduler
    val state = Var(TeachingChain(List(TeachingBlock("first", Int.MaxValue))))
    val c = new BlockchainMiningController(state, 4, scheduler.schedule)
    c.start(0);
    scheduler.drain()
    assertEquals(c.status.now().attempts, 1)
    assertEquals(state.now().blocks.head.nonce, Int.MaxValue)
    assert(!c.status.now().running)
  }
}
