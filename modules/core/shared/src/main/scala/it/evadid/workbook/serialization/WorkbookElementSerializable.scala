package it.evadid.workbook.serialization

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer
import it.evadid.core.util.io.ParsingContext
import scala.reflect.ClassTag
import scala.util.Try
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import upickle.ReadWriter
import upickle.default.*
import upickle.implicits.key

object WorkbookElementSerializable {

  /** The values of `results`, or the first of their failures. */
  def all[T](results: Seq[Either[SerializedException, T]]): Either[SerializedException, Seq[T]] =
    results.collectFirst { case Left(error) => error }.toLeft(results.collect { case Right(value) => value })

  def fromStringConstructorLike(str: String): WorkbookElementSerializable = {
    val read = ConstructorLikeSerializer.deserialize(str)
    val factory = WorkbookElementFactory.factoryFor(read.elementType)
    val fields = read.valuesWithOrder(factory.elementMapAndOrderForConstructorLike)
    val elementId = ElementId(fields.getOrElse("elementId", throw new IllegalArgumentException("Missing elementId")).str)
    WorkbookElementSerializable(elementId, read.elementType, fields - "elementId")
  }
}


/** A saved element; `elementType` is its persisted type name, under the `$type` key every saved type uses. */
case class WorkbookElementSerializable(
    elementId: ElementId,
    @key("$type") elementType: String,
    allConstructorFields: Map[String, ujson.Value]
) derives ReadWriter {

  // Single Object
  def withElementAdded(key: String, value: String): WorkbookElementSerializable = {
    withMapAdded(Map(key -> writeJs[String](value)))
  }

  def withElementAddedAs[T](key: String, value: T)(implicit rw: Writer[T]): WorkbookElementSerializable = {
    withMapAdded(Map(key -> writeJs[T](value)))
  }

  // Multiple Objects
  def withElementsAdded(key: String, value: Seq[String]): WorkbookElementSerializable = {
    withMapAdded(Map(key -> writeJs[Seq[String]](value.toList)))
  }

  def withElementsAddedAs[T](key: String, elements: Seq[T])(implicit rw: Writer[T]): WorkbookElementSerializable = {
    withMapAdded(Map(key -> writeJs[Seq[T]](elements.toList)))
  }

  // Map
  def withMapAdded(map: Map[String, ujson.Value]): WorkbookElementSerializable = {
    WorkbookElementSerializable(elementId, elementType, allConstructorFields ++ map)
  }

  // Other

  /** The value of field `elementKey`; missing or malformed, a failure naming the element and field. */
  def getElementAs[T](elementKey: String)(implicit rw: Reader[T]): Either[SerializedException, T] =
    allConstructorFields.get(elementKey).toRight(SerializedException(s"Key $elementKey not present in Element ${elementId}!"))
      .flatMap(readField(elementKey, _))

  /** The value of field `elementKey`, `defaultValue` where the field is missing; malformed, a failure. */
  def getOptionalElementAs[T](elementKey: String, defaultValue: T)(implicit rw: Reader[T]): Either[SerializedException, T] =
    allConstructorFields.get(elementKey).fold(Right(defaultValue))(readField(elementKey, _))

  def getElementsAs[T](elementKey: String)(implicit rw: Reader[T]): Either[SerializedException, Seq[T]] =
    getElementAs[Seq[T]](elementKey)

  // Derived codecs read JSON null as null; a field never holds null.
  private def readField[T: Reader](elementKey: String, value: ujson.Value): Either[SerializedException, T] =
    Try(Option(JsonText.read[T](value)).getOrElse(throw IllegalArgumentException("null is not a value"))).toEither.left.map(err =>
      SerializedException(s"Error parsing workbook element '$elementId' field '$elementKey': could not parse '${ParsingContext.preview(value.toString)}' because: ${ParsingContext.reason(err)}", err))

  def getElementsAsSerializableElement(elementKey: String): Either[SerializedException, Seq[WorkbookElementSerializable]] =
    getElementsAs[WorkbookElementSerializable](elementKey)

  /** The IDs of the elements this saved element references, found by the written form of a reference
    * ([[WorkbookElementReference.serializer]]) whatever its type, also one no factory reads.
    */
  lazy val referencedIds: Set[ElementId] = {
    def in(value: ujson.Value): Iterator[ElementId] = value match {
      case ujson.Str(text) => WorkbookElementReference.find(text).iterator.map(_.referencedId)
      case ujson.Arr(items) => items.iterator.flatMap(in)
      case ujson.Obj(fields) => fields.valuesIterator.flatMap(in)
      case _ => Iterator.empty
    }
    allConstructorFields.valuesIterator.flatMap(in).toSet
  }

  private def resolveReference[T <: WorkbookElement](ref: WorkbookElementReference, parsedElements: Map[ElementId, WorkbookElement])(using expected: ClassTag[T]): Either[SerializedException, T] =
    parsedElements.get(ref.referencedId) match {
      case None => Left(SerializedException(s"Cannot resolve required reference ${ref.referencedId} during construction!"))
      case Some(expected(element)) => Right(element)
      case Some(other) => Left(SerializedException(
        s"Expected Type of WorkbookElement ${ref.referencedId} did not match (expected ${expected.runtimeClass.getSimpleName}, was ${other.getClass.getSimpleName})!"))
    }

  def getAndResolveWorkbookElement[T <: WorkbookElement: ClassTag](elementKey: String, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, T] =
    getElementAs[WorkbookElementReference](elementKey).flatMap(resolveReference(_, parsedElements))

  def getAndResolveWorkbookElements[T <: WorkbookElement: ClassTag](elementKey: String, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, Seq[T]] =
    getElementsAs[WorkbookElementReference](elementKey).flatMap(refs => WorkbookElementSerializable.all(refs.map(resolveReference[T](_, parsedElements))))

}
