package it.evadid.workbook.elements.display

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.serialization.WorkbookElementFactory.NoRefsElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Language-map code, shown in the selected programming language (Snap! as blocks). */
case class CodeDisplay(override val elementId: String, content: LanguageMapContentId) extends WorkbookDisplayElement {
  override val associatedFactory: WorkbookElementFactory[CodeDisplay] = CodeDisplay.factory
}

object CodeDisplay {

  val factory: NoRefsElementFactory[CodeDisplay] = new NoRefsElementFactory[CodeDisplay]() {

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] =
      Map(0 -> List(VariableDisplayConfig("elementId", true)), 1 -> List(VariableDisplayConfig("content", false)))

    override def toSerializableElement(element: CodeDisplay): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("content", element.content)

    override def fromSerializedElement(f: WorkbookElementSerializable, parsedElements: Map[String, WorkbookElement]): CodeDisplay =
      CodeDisplay(f.elementId, f.getElementAs[LanguageMapContentId]("content"))
  }
}
