package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

sealed trait WorkbookImageElement extends WorkbookDisplayElement

object WorkbookImageElement {

  def apply(elementId: ElementId, languageMapContentId: LanguageMapContentId, location: ResourceLocation): WorkbookImageElement = LanguageMapBasedWorkbookImageElement(elementId, languageMapContentId, location)

  object LanguageMapBasedWorkbookImageElement {
    val factory: WorkbookElementFactory[LanguageMapBasedWorkbookImageElement] = new SimpleWorkbookElementFactory[LanguageMapBasedWorkbookImageElement]() {
      override protected val constructorFieldOrder = List("elementId", "content", "location")

      override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: LanguageMapBasedWorkbookImageElement): WorkbookElementSerializable = {
        baseElement
          .withElementAddedAs("content", infoElement.languageMapContentId)
          .withElementAddedAs[ResourceLocation]("location", infoElement.location)
          .withElementAddedAs("description", infoElement.description)
          .withElementAddedAs("copyright", infoElement.copyright)

      }

      override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, LanguageMapBasedWorkbookImageElement] =
        for {
          content <- element.getElementAs[LanguageMapContentId]("content")
          location <- element.getElementAs[ResourceLocation]("location")
          description <- element.getOptionalElementAs[Option[LanguageMapContentId]]("description", None)
          copyright <- element.getOptionalElementAs[Option[CopyrightInfo]]("copyright", None)
        } yield LanguageMapBasedWorkbookImageElement(element.elementId, content, location, description, copyright)
    }
  }

  case class LanguageMapBasedWorkbookImageElement(
      override val elementId: ElementId,
      languageMapContentId: LanguageMapContentId,
      location: ResourceLocation,
      description: Option[LanguageMapContentId] = None,
      copyright: Option[CopyrightInfo] = None
  ) extends WorkbookImageElement {
    override val associatedFactory: WorkbookElementFactory[LanguageMapBasedWorkbookImageElement] = LanguageMapBasedWorkbookImageElement.factory
  }

}
