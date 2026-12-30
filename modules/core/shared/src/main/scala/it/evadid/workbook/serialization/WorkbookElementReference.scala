package it.evadid.workbook.serialization

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.util.io.Serializer
import upickle.ReadWriter
import scala.util.Try

object WorkbookElementReference {
  val serializer: Serializer[WorkbookElementReference] = Serializer.wrapped("ElementRef", new Serializer[WorkbookElementReference]() {
    override def serialize(obj: WorkbookElementReference): String = {
      obj.referencedType.map(value => value + "/").getOrElse("") + obj.referencedId.text
    }

    override def deserialize(str: String): WorkbookElementReference = {
      val parts = str.split("/", 2)
      if (parts.length == 1) WorkbookElementReference(ElementId(parts(0)), None)
      else if (parts.length == 2) WorkbookElementReference(ElementId(parts(1)), Option(parts(0)))
      else throw new IllegalArgumentException(s"wrong format for WorkbookReference (parsing: ${str})!")
    }
  })

  given ReadWriter[WorkbookElementReference] = serializer.uPickleReadWrite

  /** The reference `text` writes, if it is one. */
  def find(text: String): Option[WorkbookElementReference] =
    Option.when(text.startsWith("ElementRef(") && text.endsWith(")"))(text).flatMap(written => Try(serializer.deserialize(written)).toOption)

}

case class WorkbookElementReference(referencedId: ElementId, referencedType: Option[String]) {
}
