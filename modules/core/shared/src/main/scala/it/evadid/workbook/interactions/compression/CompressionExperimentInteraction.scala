package it.evadid.workbook.interactions.compression

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** An experiment the learner edits; each of its `challenges` is graded once the history reached it, and its `hintCards`
  * are the author's hints, shown one after another on request.
  */
case class CompressionExperimentInteraction(elementId: ElementId, title: LanguageMapContentId, initial: CompressionExperiment,
    challenges: Seq[CompressionChallenge] = Nil, hintCards: Seq[LanguageMapContentId] = Nil)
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

  override val scaffoldingElements: Seq[HintCardScaffolder[CompressionExperiment, Unit, Unit]] =
    Option.when(hintCards.nonEmpty)(HintCardScaffolder[CompressionExperiment, Unit, Unit](hintCards)).toSeq

}

object CompressionExperimentInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[CompressionExperimentInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial", "challenges", "hintCards")

    override def finishSerialization(base: WorkbookElementSerializable, e: CompressionExperimentInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial).withElementAddedAs("challenges", e.challenges)
        .withElementAddedAs("hintCards", e.hintCards)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, CompressionExperimentInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        initial <- e.getElementAs[CompressionExperiment]("initial")
        challenges <- e.getElementAs[Seq[CompressionChallenge]]("challenges")
        hintCards <- e.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
      } yield CompressionExperimentInteraction(e.elementId, title, initial, challenges, hintCards)
  }
}
