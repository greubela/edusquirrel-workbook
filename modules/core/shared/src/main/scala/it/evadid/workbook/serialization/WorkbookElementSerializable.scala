package it.evadid.workbook.serialization

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer
import it.evadid.core.util.io.ParsingContext
import scala.reflect.ClassTag
import scala.util.control.NonFatal
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import upickle.ReadWriter
import upickle.default.*
import upickle.implicits.key

object WorkbookElementSerializable {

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

  // Get Single

  def getElement(elementKey: String): String = allConstructorFields(elementKey).str

  def getElementAs[T](elementKey: String)(implicit rw: ReadWriter[T]): T = {
    val elementValue = allConstructorFields.get(elementKey)
    if (elementValue.isEmpty) {
      throw SerializedException(s"Key $elementKey not present in Element ${elementId}!")
    } else try {
      readField(elementValue.get)
    } catch case NonFatal(err) => {
      throw SerializedException(s"Error parsing workbook element '$elementId' field '$elementKey': could not parse '${ParsingContext.preview(elementValue.get.toString)}' because: ${ParsingContext.reason(err)}", err)
    }
  }

  def getOptionalElementAs[T](elementKey: String, defaultValue: T)(implicit rw: Reader[T]): T = {
    val elementValue = allConstructorFields.get(elementKey)
    if (elementValue.isEmpty) {
      defaultValue
    } else try {
      readField(elementValue.get)
    } catch case NonFatal(err) => {
      throw SerializedException(s"Error parsing workbook element '$elementId' field '$elementKey': could not parse '${ParsingContext.preview(elementValue.get.toString)}' because: ${ParsingContext.reason(err)}", err)
    }
  }

  // Derived codecs read JSON null as null; a field never holds null.
  private def readField[T: Reader](value: ujson.Value): T =
    Option(JsonText.read[T](value)).getOrElse(throw IllegalArgumentException("null is not a value"))

  def getElementsAs[T](elementKey: String)(implicit rw: Reader[T]): Seq[T] = {
    JsonText.read[Seq[T]](allConstructorFields(elementKey))
  }

  // Other

  def getElementsAsSerializableElement(elementKey: String): Seq[WorkbookElementSerializable] = {
    getElementsAs[WorkbookElementSerializable](elementKey)
  }

  private def resolveReference[T <: WorkbookElement](ref: WorkbookElementReference, parsedElements: Map[ElementId, WorkbookElement])(using expected: ClassTag[T]): T =
    parsedElements.get(ref.referencedId) match {
      case None => throw SerializedException(s"Cannot resolve required reference ${ref.referencedId} during construction!")
      case Some(expected(element)) => element
      case Some(other) => throw SerializedException(
        s"Expected Type of WorkbookElement ${ref.referencedId} did not match (expected ${expected.runtimeClass.getSimpleName}, was ${other.getClass.getSimpleName})!")
    }

  def getAndResolveWorkbookElement[T <: WorkbookElement: ClassTag](elementKey: String, parsedElements: Map[ElementId, WorkbookElement]): T = {
    resolveReference(getElementAs[WorkbookElementReference](elementKey), parsedElements)
  }

  def getAndResolveWorkbookElements[T <: WorkbookElement: ClassTag](elementKey: String, parsedElements: Map[ElementId, WorkbookElement]): Seq[T] = {
    val refs: Seq[WorkbookElementReference] = getElementsAs[WorkbookElementReference](elementKey)
    refs.map(curRef => resolveReference[T](curRef, parsedElements))
  }

}
