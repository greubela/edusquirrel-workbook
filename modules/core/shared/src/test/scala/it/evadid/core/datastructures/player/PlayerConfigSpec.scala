package it.evadid.core.datastructures.player

import munit.FunSuite

class PlayerConfigSpec extends FunSuite {
  test("playing ends at the last position, or starts over from it with loop; a single position never plays") {
    val once = PlayerConfig()
    val looping = PlayerConfig(loop = true)
    assertEquals(Seq(0, 1, 2).map(once.next(_, 2)), Seq(Some(1), Some(2), None))
    assertEquals(Seq(0, 1, 2).map(looping.next(_, 2)), Seq(Some(1), Some(2), Some(0)))
    assertEquals(Seq(once, looping).map(_.next(0, 0)), Seq(None, None))
  }

  test("moves stay within the positions") {
    import PlayerMove.*
    assertEquals(Seq(First, Previous, Next, Last, To(1), To(9), To(-3)).map(_.target(2, 3)), Seq(0, 1, 3, 3, 1, 3, 0))
    assertEquals((Previous.target(0, 3), Next.target(3, 3)), (0, 3))
  }
}
