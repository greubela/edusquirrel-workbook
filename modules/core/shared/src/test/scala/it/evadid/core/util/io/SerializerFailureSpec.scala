package it.evadid.core.util.io

import it.evadid.distribution.command.SerializedException
import munit.FunSuite
import upickle.default.*

class SerializerFailureSpec extends FunSuite {
  private val failing = new Serializer[Int] {
    def serialize(value: Int): String = if value < 0 then throw IllegalStateException("negative") else value.toString
    def deserialize(text: String): Int = text.toInt
  }

  test("try variants report failures as serialized exceptions with a bounded preview") {
    assertEquals(failing.trySerialize(4), Right("4"))
    val serializeError = failing.trySerialize(-1).swap.toOption.get
    assert(serializeError.getMessage.contains("Serialization of '-1'"), serializeError.getMessage)
    assertEquals(failing.tryDeserialize("12"), Right(12))
    val deserializeError = failing.tryDeserialize("x" * 100).swap.toOption.get
    assert(deserializeError.getMessage.startsWith("Error during Deserialisation of '" + "x" * 60 + "':"), deserializeError.getMessage)
    assertEquals(failing.trySerializeAll(List(1, -2, 3)), TypeConverter.ConverterResult(Set(-2), Set("1", "3")))
    assertEquals(failing.tryDeserializeAll(List("1", "two")), TypeConverter.ConverterResult(Set(1), Set("two")))
  }

  test("constructor-like serializers wrap and unwrap their payload and reject other constructors") {
    val wrapped = Serializer.constructorLikeSerializer[Int]("Box")(_.toString)(_.trim.toInt)
    assertEquals(wrapped.serialize(5), "Box(5)")
    assertEquals(wrapped.deserialize(" Box( 7 ) "), 7)
    intercept[SerializedException](wrapped.deserialize("Crate(7)"))
    intercept[SerializedException](wrapped.deserialize("Box(x)"))
  }

  test("string literals accept both quote styles, triple quotes and optional bare text") {
    val strict = Serializer.stringLiteralIO()
    assertEquals(strict.serialize("text"), "\"text\"")
    assertEquals(strict.serialize("'kept'"), "'kept'")
    assertEquals(strict.deserialize(" \"\"\"multi\nline\"\"\" "), "multi\nline")
    assertEquals(strict.deserialize("'single'"), "single")
    intercept[IllegalArgumentException](strict.deserialize("bare"))
    val lenient = Serializer.stringLiteralIO(parseEverything = true)
    assertEquals(lenient.serialize("bare"), "bare")
    assertEquals(lenient.deserialize(" bare "), "bare")
  }
}
