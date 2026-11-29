package it.evadid.workbook.elements.display

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.serialization.WorkbookElementFactory.NoRefsElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Language-map text, shown in the format its entry declares (plain, Markdown or HTML). */
case class TextDisplay(override val elementId: String, content: LanguageMapContentId) extends WorkbookDisplayElement {
  override val associatedFactory: WorkbookElementFactory[TextDisplay] = TextDisplay.factory
}

object TextDisplay {

  val factory: NoRefsElementFactory[TextDisplay] = new NoRefsElementFactory[TextDisplay]() {

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] =
      Map(0 -> List(VariableDisplayConfig("elementId", true)), 1 -> List(VariableDisplayConfig("content", false)))

    override def toSerializableElement(element: TextDisplay): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("content", element.content)

    override def fromSerializedElement(f: WorkbookElementSerializable, parsedElements: Map[String, WorkbookElement]): TextDisplay =
      TextDisplay(f.elementId, f.getElementAs[LanguageMapContentId]("content"))
  }
}
