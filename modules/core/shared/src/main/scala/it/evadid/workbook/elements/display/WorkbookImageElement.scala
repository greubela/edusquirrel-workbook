package it.evadid.workbook.elements.display

import it.evadid.core.datastructures.file.CopyrightInfo
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.WorkbookDisplayElement
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

sealed trait WorkbookImageElement extends WorkbookDisplayElement

object WorkbookImageElement {

  def apply(elementId: String, languageMapContentId: LanguageMapContentId, location: ResourceLocation): WorkbookImageElement = LanguageMapBasedWorkbookImageElement(elementId, languageMapContentId, location)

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

      override def finishDeserialization(element: WorkbookElementSerializable): LanguageMapBasedWorkbookImageElement = {
        LanguageMapBasedWorkbookImageElement(element.elementId,
          element.getElementAs[LanguageMapContentId]("content"),
          element.getElementAs[ResourceLocation]("location"),
          element.getOptionalElementAs[Option[LanguageMapContentId]]("description", None),
          element.getOptionalElementAs[Option[CopyrightInfo]]("copyright", None)
        )
      }
    }
  }

  case class LanguageMapBasedWorkbookImageElement(
                                                   override val elementId: String,
                                                   languageMapContentId: LanguageMapContentId,
                                                   location: ResourceLocation,
                                                   description: Option[LanguageMapContentId] = None,
                                                   copyright: Option[CopyrightInfo] = None
                                                 ) extends WorkbookImageElement {
    override val associatedFactory: WorkbookElementFactory[LanguageMapBasedWorkbookImageElement] = LanguageMapBasedWorkbookImageElement.factory
  }


}
