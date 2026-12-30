package it.evadid.evacuation.core.graphic

import it.evadid.evacuation.core.datastructures.matrix.{Direction, MatrixPosition}
import it.evadid.evacuation.core.graphic.sprites.*
import it.evadid.evacuation.core.graphic.model.*
import it.evadid.evacuation.core.graphic.spritemap.*
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class EvacuationGraphicSpec extends FunSuite {
  test("font CSS supports every style combination") {
    for ((bold, italic, prefix) <- List((false, false, ""), (true, false, "bold "), (false, true, "italic "), (true, true, "italic bold "))) {
      assertEquals(EvaFont(12.5, "School", bold, italic).toCSSString, prefix + "12.5px \"School\"")
    }
  }
  test("floor properties accept exactly eight binary flags") {
    for (invalid <- List("", "1111111", "111111111", "1111111x", " 11111111")) assertEquals(FloorSpriteProperties(invalid), None)
    assert(FloorSpriteProperties.open.isFullyOpen())
    assert(!FloorSpriteProperties.open.isOneClosed())
    assert(FloorSpriteProperties.closed.isFullyClosed())
    assert(FloorSpriteProperties.closed.isOneClosed())
  }
  test("every floor flag enables its corresponding neighboring cell") {
    val origin = MatrixPosition(10, 20)
    val deltas = List((0, -1), (-1, -1), (-1, 0), (-1, 1), (0, 1), (1, 1), (1, 0), (1, -1))
    deltas.zipWithIndex.foreach { (delta, index) =>
      val flags = List.tabulate(8)(i => if (i == index) '1' else '0').mkString
      val properties = FloorSpriteProperties(flags).get
      assertEquals(properties.reachableFrom(origin), Set(origin, MatrixPosition(10 + delta._1, 20 + delta._2)))
      assert(!properties.isFullyClosed())
      assert(!properties.isFullyOpen())
    }
    assertEquals(FloorSpriteProperties.closed.reachableFrom(origin), Set(origin))
    assertEquals(FloorSpriteProperties.open.reachableFrom(origin).size, 9)
  }
  test("sprite identifiers resolve supported layouts and reject unknown combinations") {
    for (id <- SpriteMapResourceIdentifier.values) {
      assertEquals(SpriteMapResourceIdentifier.getFrom(id.id), Some(id))
      assertEquals(id.desiredColsInSelection, if (id.layout == "default") 9 else 7)
    }
    for (invalid <- List("", "unknown32", "default", "default999", "topdownx")) assertEquals(SpriteMapResourceIdentifier.getFrom(invalid), None)
  }
  test("the fitting sprite map is the largest of the layout within the width, else its smallest") {
    import SpriteMapResourceIdentifier.*
    assertEquals(fitting("default", 43, 890), Some(default16))
    assertEquals(fitting("default", 8, 890), Some(default32))
    assertEquals(fitting("topdown", 43, 890), Some(topdown16))
    assertEquals(fitting("default", 64, 10), Some(default1))
    assertEquals(fitting("unknown", 8, 890), None)
  }
  test("concrete sprite codecs preserve frame lists, properties and direction maps") {
    val frame = FrameData("floor")
    assertRoundTrips(BasicSprite(1, "basic", frame))
    assertRoundTrips(BasicPersonSprite(2, "person", frame))
    assertRoundTrips(BasicOverlaySprite(3, "overlay", frame, 127))
    assertRoundTrips(BasicFloorSprite(4, "floor", frame, FloorSpriteProperties.open, true))
    assertRoundTrips(BasicAnimatedSprite(5, "animated", List(frame, FrameData("next"))))
    assertRoundTrips(AnimatedOverlaySprite(6, "animated overlay", List(frame), 128))
    assertRoundTrips(AnimatedPersonSprite(7, "moving", Map(Direction.BOTTOM -> List(frame), Direction.TOP -> List(FrameData("up")))))
  }
  test("animated person frames wrap and retain direction") {
    val down = List(FrameData("d0"), FrameData("d1"))
    val sprite = AnimatedPersonSprite(1, "person", Map(Direction.BOTTOM -> down, Direction.TOP -> List(FrameData("u0"))))
    assertEquals(sprite.frameData, down.head)
    assertEquals(sprite.getFrame(3, Direction.BOTTOM), down(1))
    assertEquals(sprite.getFrame(-1, Direction.BOTTOM), down(1))
    assertEquals(sprite.getFrame(Long.MaxValue, Direction.TOP), FrameData("u0"))
  }

}
