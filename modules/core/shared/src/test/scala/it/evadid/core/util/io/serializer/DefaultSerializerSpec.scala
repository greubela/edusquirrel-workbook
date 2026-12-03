package it.evadid.core.util.io.serializer

import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.util.io.serializer.DefaultSerializerSpec.Tree
import it.evadid.distribution.command.SerializedException
import munit.FunSuite
import upickle.default.*

import java.time.Instant
import scala.compiletime.testing.typeCheckErrors

class DefaultSerializerSpec extends FunSuite {

  test("instants are written as UTC text with exactly nine fractional digits") {
    val time = Instant.parse("2026-11-20T07:05:30Z")
    assertEquals(write(time), "\"2026-11-20T07:05:30.000000000Z\"")
    assertEquals(DefaultSerializer.instantText(time.plusMillis(5).plusNanos(7)), "2026-11-20T07:05:30.005000007Z")
    for (instant <- List(time, time.plusNanos(1), Instant.EPOCH, Instant.MIN, Instant.MAX))
      assertEquals(read[Instant](write(instant)), instant)
    val ordered = List(Instant.EPOCH, time, time.plusNanos(1), time.plusSeconds(1))
    assertEquals(ordered.map(DefaultSerializer.instantText).sorted, ordered.map(DefaultSerializer.instantText), "four-digit years sort as text")
  }

  test("throwables are stored as serialized exceptions with their cause chain") {
    val original = IllegalArgumentException("outer", IllegalStateException("inner"))
    val restored = DefaultSerializer.serializerException.deserialize(DefaultSerializer.serializerException.serialize(original))
    assertEquals(restored.getMessage, "outer")
    restored match {
      case serialized: SerializedException => assertEquals(serialized.cause.map(_.getMessage), Some("inner"))
      case other => fail(s"Unexpected $other")
    }
  }

  test("string maps are JSON objects") {
    val map = Map("a" -> "1", "b" -> "x\"y")
    assertEquals(ujson.read(DefaultSerializer.serializerJsonStringMap.serialize(map)), ujson.Obj("a" -> "1", "b" -> "x\"y"))
    assertEquals(DefaultSerializer.serializerJsonStringMap.deserialize("""{"k":"v"}"""), Map("k" -> "v"))
  }

  /** Each value is written as `expected` and read back. */
  private def writtenAs[T](codec: ReadWriter[T], expected: String, values: T*): Unit = values.foreach { value =>
    assertEquals(write(value)(using codec), expected)
    assertEquals(read[T](expected)(using codec), value)
  }

  // Sets of up to four items iterate in insertion order, larger ones in hash order.
  test("canonical sets and maps of plain types are written in one order, by their items' JSON text") {
    writtenAs(DefaultSerializer.canonicalSet(readwriter[Int]), "[1,10,100,2,9]",
      Set(9, 100, 2, 10, 1), Set(1, 2, 9, 10, 100), Set(100, 10, 9, 2, 1))
    writtenAs(DefaultSerializer.canonicalSet(readwriter[Int]), "[10,9]", Set(9, 10), Set(10, 9))
    writtenAs(DefaultSerializer.canonicalSet(readwriter[String]), """["a","b","c"]""", Set("c", "a", "b"), Set("b", "c", "a"))
    writtenAs(DefaultSerializer.canonicalMap(readwriter[Int], readwriter[String]), """[[1,"one"],[10,"ten"],[2,"two"]]""",
      Map(2 -> "two", 10 -> "ten", 1 -> "one"), Map(1 -> "one", 2 -> "two", 10 -> "ten"))
  }

  test("a derived recursive type writes its own sets in one order") {
    val (x, y, z) = (Tree("x", Set.empty), Tree("y", Set.empty), Tree("z", Set.empty))
    writtenAs(readwriter[Tree],
      """{"label":"root","children":[{"label":"a","children":[{"label":"x","children":[]},{"label":"y","children":[]},""" +
        """{"label":"z","children":[]}]},{"label":"b","children":[{"label":"x","children":[]},{"label":"y","children":[]}]}]}""",
      Tree("root", Set(Tree("b", Set(y, x)), Tree("a", Set(z, y, x)))), Tree("root", Set(Tree("a", Set(x, y, z)), Tree("b", Set(x, y)))))
  }

  test("canonical sets and maps take their codecs explicitly") {
    assertEquals(typeCheckErrors("val codec: ReadWriter[Set[Int]] = DefaultSerializer.canonicalSet(readwriter[Int])"), Nil)
    assert(typeCheckErrors("val codec: ReadWriter[Set[Int]] = DefaultSerializer.canonicalSet").nonEmpty)
    assert(typeCheckErrors("val codec: ReadWriter[Map[Int, String]] = DefaultSerializer.canonicalMap").nonEmpty)
  }
}

object DefaultSerializerSpec {
  case class Tree(label: String, children: Set[Tree]) derives ReadWriter

  object Tree {
    given ReadWriter[Set[Tree]] = DefaultSerializer.canonicalSet(readwriter[Tree])
  }
}
