package it.evadid.core.util.io

import it.evadid.distribution.command.SerializedException
import munit.FunSuite
import upickle.default.*

class SerializerPackageSpec extends FunSuite {
  private val plainString = new Serializer[String] {
    def serialize(value: String): String = value

    def deserialize(value: String): String = value
  }
  test("constructor-like wrappers trim outer whitespace without losing payload characters") {
    val io = Serializer.constructorLikeSerializer("Value", plainString)
    assertEquals(io.deserialize("  Value( payload )  "), " payload ")
    assertEquals(io.deserialize(io.serialize("a(b)c")), "a(b)c")
    assertEquals(io.deserialize("Value()"), "")
  }
  test("safe sequence decoding retains valid entries around serialized failures") {
    val io = new Serializer[Int] {
      def serialize(value: Int): String = value.toString

      def deserialize(value: String): Int = if (value == "bad") throw SerializedException("bad") else value.toInt
    }
    assertEquals(read[Seq[Int]]("[\"1\",\"bad\",\"2\"]")(using io.safeSeqReadWriter), Seq(1, 2))
    assertEquals(write[Seq[Int]](Seq(1, 2))(using io.safeSeqReadWriter), "[\"1\",\"2\"]")
  }
  test("optional string serialization preserves significant whitespace") {
    val value = Some(" Grüße ")
    assertEquals(Serializer.fromUpickleJson[Option[String]].deserialize(Serializer.fromUpickleJson[Option[String]].serialize(value)), value)
  }
  test("mapped serializers retain the original failure cause") {
    val numbers = new Serializer[BigInt] {
      def serialize(value: BigInt): String = value.toString

      def deserialize(value: String): BigInt = BigInt(value)
    }
    val io = numbers.map(_.toInt, BigInt(_))
    val error = intercept[SerializedException](io.deserialize("invalid"))
    assert(error.cause.nonEmpty)
    assert(error.cause.get.msg.contains("invalid"))
    val rejecting = plainString.map(identity, (_: String) => throw new IllegalArgumentException("rejected"))
    val serializationError = intercept[SerializedException](rejecting.serialize("value"))
    assertEquals(serializationError.cause.get.msg, "rejected")
  }
  test("serializer adapters do not hide fatal errors behind a parsing fallback") {
    val fatal = new Serializer[String] {
      def serialize(value: String): String = throw new LinkageError("fatal serialize")

      def deserialize(value: String): String = throw new LinkageError("fatal read")
    }
    val mapped = fatal.map(identity, identity)
    val writeError = try {
      mapped.serialize("x");
      None
    } catch {
      case e: LinkageError => Some(e)
    }
    assertEquals(writeError.map(_.getMessage), Some("fatal serialize"))
    val readError = try {
      mapped.deserialize("x");
      None
    } catch {
      case e: LinkageError => Some(e)
    }
    assertEquals(readError.map(_.getMessage), Some("fatal read"))
  }

  test("mapped serializers retain the failing stage and original cause") {
    val parseError = new IllegalArgumentException("base parsing")
    val convertError = new IllegalStateException("conversion")
    val base = new Serializer[String] {
      def serialize(value: String): String = value

      def deserialize(value: String): String = if value == "bad" then throw parseError else value
    }
    val mapped = base.map[Int](_ => throw convertError, _.toString)
    assert(intercept[SerializedException](mapped.deserialize("bad")).cause.exists(_.msg == parseError.getMessage))
    val failed = intercept[SerializedException](mapped.deserialize("valid"))
    assert(failed.cause.exists(_.msg == convertError.getMessage))
    assert(failed.getMessage.contains("String"))
  }

}
