package it.evadid.workbook.interactions.compression

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** An experiment the learner edits; each of its `challenges` is graded once the history reached it. */
case class CompressionExperimentInteraction(elementId: ElementId, title: LanguageMapContentId, initial: CompressionExperiment,
    challenges: Seq[CompressionChallenge] = Nil)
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

  override val gradingElements: Seq[CompressionChallengeGrader] = challenges.map(CompressionChallengeGrader(_))

}

object CompressionExperimentInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[CompressionExperimentInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial", "challenges")

    override def finishSerialization(base: WorkbookElementSerializable, e: CompressionExperimentInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial).withElementAddedAs("challenges", e.challenges)

    override def finishDeserialization(e: WorkbookElementSerializable): CompressionExperimentInteraction =
      CompressionExperimentInteraction(e.elementId, e.getElementAs[LanguageMapContentId]("title"), e.getElementAs[CompressionExperiment]("initial"),
        e.getElementAs[Seq[CompressionChallenge]]("challenges"))
  }
}
