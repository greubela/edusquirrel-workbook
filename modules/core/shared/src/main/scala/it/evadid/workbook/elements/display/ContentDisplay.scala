package it.evadid.workbook.elements.display

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.serialization.WorkbookElementFactory.NoRefsElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** A language-map entry, shown as it declares: text in its format, code in the selected programming language. */
case class ContentDisplay(override val elementId: String, content: LanguageMapContentId) extends WorkbookDisplayElement {
  override val associatedFactory: WorkbookElementFactory[ContentDisplay] = ContentDisplay.factory
}

object ContentDisplay {

  val factory: NoRefsElementFactory[ContentDisplay] = new NoRefsElementFactory[ContentDisplay]() {

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] =
      Map(0 -> List(VariableDisplayConfig("elementId", true)), 1 -> List(VariableDisplayConfig("content", false)))

    override def toSerializableElement(element: ContentDisplay): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("content", element.content)

    override def fromSerializedElement(f: WorkbookElementSerializable, parsedElements: Map[String, WorkbookElement]): ContentDisplay =
      ContentDisplay(f.elementId, f.getElementAs[LanguageMapContentId]("content"))
  }
}
