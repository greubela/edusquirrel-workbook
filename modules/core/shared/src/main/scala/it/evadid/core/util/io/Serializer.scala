package it.evadid.core.util.io

import it.evadid.core.util.io.TypeConverter.ConverterResult
import it.evadid.distribution.command.SerializedException
import upickle.*
import upickle.default.readwriter

import scala.util.Try
import scala.util.control.NonFatal

trait Serializer[T] extends TypeConverter[T, String] {
  override def convertToO(in: T): String = serialize(in)

  override def convertToI(in: String): T = deserialize(in)

  lazy val safeSeqReadWriter: ReadWriter[Seq[T]] = readwriter[ujson.Value].bimap(
    (seq: Seq[T]) => ujson.Arr(seq.map(item => writeJs(item)(using uPickleReadWrite)) *),
    (json: ujson.Value) => json.arr.flatMap { elementBlob =>
      try Some(JsonText.read[T](elementBlob)(using uPickleReadWrite))
      catch case NonFatal(_) => None
    }.toSeq
  )

  def trySerializeAll(in: IterableOnce[T]): ConverterResult[T, String] = super.tryConvertAllToO(in)

  def tryDeserializeAll(in: IterableOnce[String]): ConverterResult[T, String] = super.tryConvertAllToI(in)

  def trySerialize(obj: T): Either[SerializedException, String] = try {
    Right(serialize(obj))
  } catch case NonFatal(err) => {
    Left(SerializedException(s"Error during Serialization of '${obj.toString.take(60)}': ${err.getMessage}", err))
  }

  def tryDeserialize(str: String): Either[SerializedException, T] = try {
    Right(deserialize(str))
  } catch case NonFatal(err) => {
    Left(SerializedException(s"Error during Deserialisation of '${str.take(60)}': ${err.getMessage}", err))
  }

  def serialize(obj: T): String

  def deserialize(str: String): T

  lazy val uPickleReadWrite: ReadWriter[T] = readwriter[String].bimap[T](nonString => serialize(nonString), string => deserialize(string))

  def map[O](funcForward: T => O, funcBackward: O => T): Serializer[O] = new Serializer[O] {
    override def serialize(obj: O): String = try {
      Serializer.this.serialize(funcBackward(obj))
    } catch case NonFatal(err) => {
      throw SerializedException(s"Cannot serialize obj of type ${obj.getClass.getSimpleName} (${obj.toString.take(60)}): ${err.getMessage} ", err)
    }

    override def deserialize(str: String): O = {
      val baseValue = Try(Serializer.this.deserialize(str)).fold(
        error => throw SerializedException(s"Could not parse str ${str.take(60)} with base parser: >>${error.getMessage}<<", error),
        identity)
      try funcForward(baseValue)
      catch case NonFatal(error) =>
        val valueType = Option(baseValue).map(_.getClass.getSimpleName).getOrElse("null")
        val valueSummary = Option(baseValue).fold("null")(_.toString.take(60))
        throw SerializedException(s"Could not convert obj $valueType ('$valueSummary') with funcForward: ${error.getMessage}", error)

    }
  }

}


object Serializer {


  /** Opaque source text for unknown language literals; never a codec for arbitrary values. */
  val rawStringIO: Serializer[String] = new Serializer[String] {
    override def serialize(value: String): String = value

    override def deserialize(value: String): String = value
  }

  /** `Name(text)`: one value's text wrapped in a type name, e.g. `ElementRef(...)`. Unlike
    * [[it.evadid.core.util.io.serializer.ConstructorLikeSerializer]], which writes a value's JSON fields as arguments,
    * this wraps a single text.
    */
  def wrapped[T](constructorName: String)(forward: T => String)(backward: String => T): Serializer[T] = {
    wrapped(constructorName, new Serializer[T]() {
      override def serialize(obj: T) = forward(obj)

      override def deserialize(str: String): T = backward(str)
    })
  }


  /** `Name(text)` around the text `base` writes; see the overload above. */
  def wrapped[T](constructorName: String, base: Serializer[T]): Serializer[T] = new Serializer[T] {
    override def serialize(obj: T): String = {
      constructorName + "(" + base.serialize(obj) + ")"
    }

    override def deserialize(str: String): T =
      try {
        val trimmed = str.trim
        if (trimmed.startsWith(constructorName + "(") && trimmed.endsWith(")")) {
          val withoutEnd = trimmed.substring(0, trimmed.length - 1)
          val cleaned = withoutEnd.substring(constructorName.length + 1, withoutEnd.length)
          base.deserialize(cleaned)
        } else {
          throw new IllegalArgumentException(s"Serializer.wrapped('$constructorName') cannot read $str")
        }
      } catch case NonFatal(err) => {
        throw SerializedException(s"ConstructorLikeSerializer cannot deserialize ${str}", err)
      }
  }

  /** `T` as JSON text through its uPickle codec. */
  def fromUpickleJson[T](using upickle: ReadWriter[T]): Serializer[T] = new Serializer[T] {
    def serialize(in: T): String =
      try JsonText.write(in)(using upickle)
      catch case NonFatal(error) =>
        val name = Option(in).fold("null")(_.getClass.getSimpleName)
        throw SerializedException(s"Error serializing $name because: ${ParsingContext.reason(error)}", error)

    def deserialize(in: String): T = ParsingContext("JSON value", in) {
      JsonText.read(in)(using upickle)
    }
  }

  /** Source-code string literals accept both quote styles; this is not a JSON codec. */
  def stringLiteralIO(parseEverything: Boolean = false): Serializer[String] = new Serializer[String] {
    private def enclosedBy(value: String, quote: String): Boolean = value.startsWith(quote) && value.endsWith(quote)

    private def isQuoted(value: String): Boolean = enclosedBy(value, "\"") || enclosedBy(value, "'")

    override def serialize(value: String): String =
      if (isQuoted(value) || parseEverything) value
      else s"\"$value\""

    override def deserialize(value: String): String = {
      val trimmed = value.trim
      if (enclosedBy(trimmed, "\"\"\"") && trimmed.length >= 6)
        trimmed.substring(3, trimmed.length - 3)
      else if (isQuoted(trimmed) && trimmed.length >= 2)
        trimmed.substring(1, trimmed.length - 1)
      else if (parseEverything) trimmed
      else throw new IllegalArgumentException("Expected a quoted string literal")
    }
  }
}
