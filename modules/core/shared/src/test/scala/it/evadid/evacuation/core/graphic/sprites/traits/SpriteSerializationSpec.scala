package it.evadid.evacuation.core.graphic.sprites.traits

import it.evadid.evacuation.core.datastructures.matrix.Direction
import it.evadid.evacuation.core.graphic.spritemap.{FloorSpriteProperties, FrameData}
import it.evadid.evacuation.core.graphic.sprites.*
import munit.FunSuite
import upickle.default.{read, write, writeJs}

class SpriteSerializationSpec extends FunSuite {
  private val frame = FrameData("person.png")
  private val floor = FloorSpriteProperties("10101010").get
  private val sprites: Seq[Sprite] = Seq(
    BasicSprite(1, "basic", frame), BasicFloorSprite(2, "floor", frame, floor, true),
    BasicPersonSprite(3, "person", frame), BasicAnimatedSprite(4, "animated", List(frame)),
    AnimatedPersonSprite(5, "walking", Map(Direction.BOTTOM -> List(frame))),
    BasicOverlaySprite(6, "overlay", frame, 128), AnimatedOverlaySprite(7, "animated overlay", List(frame), 64))

  test("every supported sprite preserves its concrete type and fields in polymorphic storage") {
    sprites.foreach { original =>
      val json = write[Sprite](original)
      assertEquals(read[Sprite](json), original)
      assert(writeJs[Sprite](original).obj("kind").str.nonEmpty)
    }
  }

  test("unknown tags and unsupported implementations fail explicitly") {
    val unknown = ujson.Obj("kind" -> "MissingSprite", "payload" -> ujson.Obj())
    val error = intercept[Exception](read[Sprite](unknown))
    val messages = Iterator.iterate[Throwable](error)(_.getCause).takeWhile(_ != null).map(_.getMessage).mkString(" ")
    assert(messages.contains("Unknown sprite"), messages)
    val custom = new Sprite {
      val name = "custom"
      val id = 99

      def frameData = frame
    }
    intercept[IllegalArgumentException](write[Sprite](custom))
  }

  test("subtype codecs accept their own variant and reject other sprite kinds") {
    val personCodec = Sprite.subtypeCodec[PersonSprite]
    val person: PersonSprite = BasicPersonSprite(3, "person", frame)
    assertEquals(read[PersonSprite](write(person)(using personCodec))(using personCodec), person)
    intercept[Exception](read[PersonSprite](write[Sprite](sprites.head))(using personCodec))
  }
}
