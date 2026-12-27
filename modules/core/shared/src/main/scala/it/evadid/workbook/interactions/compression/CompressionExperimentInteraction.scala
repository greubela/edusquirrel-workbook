package it.evadid.workbook.interactions.compression

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

case class CompressionExperimentInteraction(elementId: ElementId, title: LanguageMapContentId, initial: CompressionExperiment)
  extends WorkbookInteractionElement[CompressionExperimentInteractionFormat.type] {

  override val defaultValue = initial
  override lazy val childrenOfThisElement = Nil

  override def validateState(value: CompressionExperiment): Unit = {
    checked(value);
    ()
  }

  private def checked(value: CompressionExperiment): CompressionExperiment = {
    require(value.getClass == initial.getClass, "Stored compression experiment must match the exercise type")
    value
  }

  override val associatedFactory = CompressionExperimentInteraction.factory

}

object CompressionExperimentInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[CompressionExperimentInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: CompressionExperimentInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): CompressionExperimentInteraction =
      CompressionExperimentInteraction(e.elementId, e.getElementAs[LanguageMapContentId]("title"), e.getElementAs[CompressionExperiment]("initial"))
  }
}
