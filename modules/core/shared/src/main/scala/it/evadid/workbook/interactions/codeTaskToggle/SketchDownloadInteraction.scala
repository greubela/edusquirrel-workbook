package it.evadid.workbook.interactions.codeTaskToggle

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.serialization.WorkbookElementFactory.SimpleWorkbookElementFactory
import it.evadid.workbook.serialization.WorkbookElementSerializable
import upickle.default.*
import it.evadid.workbook.abstractions.InteractionFormat.*

/** Downloads an Arduino sketch once a reorder task is solved. To do (docs/project/interaction-consolidation.md): it is no
  * answer but saves an empty text as one; it stays until Arduino C is planned as a language of `ProgrammingExercise`.
  */
case class SketchDownloadInteraction(
    override val elementId: ElementId,
    buttonLabel: LanguageMapContentId,
    filenameRelativeToWorkbookResources: String,
    sketchContent: String,
    unlockWhenReorderCorrect: ElementId
) extends WorkbookInteractionElement[TextInteractionFormat.type] {

  override val associatedFactory = SketchDownloadInteraction.factory

  override val defaultValue: String = ""

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()

}

object SketchDownloadInteraction {

  val factory = new SimpleWorkbookElementFactory[SketchDownloadInteraction]() {
    override protected val constructorFieldOrder = List("elementId", "buttonLabel", "filename", "sketchContent", "unlockWhenReorderCorrect")

    override def finishSerialization(baseElement: WorkbookElementSerializable, e: SketchDownloadInteraction): WorkbookElementSerializable = {
      baseElement
        .withElementAddedAs("buttonLabel", e.buttonLabel)
        .withElementAdded("filename", e.filenameRelativeToWorkbookResources)
        .withElementAdded("sketchContent", e.sketchContent)
        .withElementAddedAs("unlockWhenReorderCorrect", e.unlockWhenReorderCorrect)
    }

    override def finishDeserialization(f: WorkbookElementSerializable): SketchDownloadInteraction = {
      SketchDownloadInteraction(f.elementId, f.getElementAs[LanguageMapContentId]("buttonLabel"), f.getElementAs("filename"), f.getElementAs("sketchContent"), f.getElementAs("unlockWhenReorderCorrect"))
    }
  }
}
