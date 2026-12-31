package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.elements.WorkbookContent
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.serialization.WorkbookElementFactory.NoRefsElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** Any [[WorkbookContent]] on its own line: a language-map entry as it declares (text in its format, code in the selected
  * programming language, an image), or content derived from programs and drawings with its name.
  */
case class ContentDisplay(override val elementId: ElementId, content: WorkbookContent) extends WorkbookDisplayElement {
  override def shownContents: Seq[WorkbookContent] = Seq(content)

  override val associatedFactory: WorkbookElementFactory[ContentDisplay] = ContentDisplay.factory
}

object ContentDisplay {

  /** The language map entry `content` on its own line. */
  def text(elementId: ElementId, content: LanguageMapContentId): ContentDisplay = ContentDisplay(elementId, WorkbookContent(content))

  /** The text `prompt` of the answer `answerId`, shown above it as `<answerId>-prompt`. */
  def prompt(answerId: ElementId, prompt: LanguageMapContentId): ContentDisplay = text(ElementId(s"${answerId.text}-prompt"), prompt)

  val factory: NoRefsElementFactory[ContentDisplay] = new NoRefsElementFactory[ContentDisplay]() {

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] =
      Map(0 -> List(VariableDisplayConfig("elementId", true)), 1 -> List(VariableDisplayConfig("content", false)))

    override def toSerializableElement(element: ContentDisplay): WorkbookElementSerializable =
      toFactoryBase(element).withElementAddedAs("content", element.content)

    override def fromSerializedElement(f: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, ContentDisplay] =
      f.getElementAs[WorkbookContent]("content").map(ContentDisplay(f.elementId, _))
  }
}
