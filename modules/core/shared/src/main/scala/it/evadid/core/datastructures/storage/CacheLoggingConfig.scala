package it.evadid.core.datastructures.storage

import it.evadid.core.util.io.Serializer

/** How an [[EvaDataCache]] shows inputs and outputs in its log: serialized and cut to `printMaxChars` characters
  * where a serializer is given, otherwise by their type's name (which is cheap and reveals no content).
  */
final case class CacheLoggingConfig[I, O](
    serializerIn: Option[Serializer[I]] = None,
    serializerOut: Option[Serializer[O]] = None,
    printMaxChars: Int = 20
) {
  require(printMaxChars > 0, "printMaxChars must be positive")

  def formatInput(in: I): String = format(serializerIn, in)

  def formatOutput(out: O): String = format(serializerOut, out)

  private def format[T](serializer: Option[Serializer[T]], value: T): String = serializer.fold(typeName(value))(
    _.trySerialize(value).fold(_ => typeName(value), text => if text.length <= printMaxChars then text else text.take(printMaxChars) + "…"))

  // Scala.js has no class for plain JavaScript objects (such as a module namespace): their getClass is null.
  private def typeName(value: Any): String =
    Option(value).fold("null")(present => Option(present.getClass).fold("JavaScript object")(_.getSimpleName))
}
