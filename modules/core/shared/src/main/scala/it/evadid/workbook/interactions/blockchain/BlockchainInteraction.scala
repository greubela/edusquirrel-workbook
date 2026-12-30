package it.evadid.workbook.interactions.blockchain

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

import it.evadid.workbook.abstractions.InteractionFormat.*

case class BlockchainInteraction(elementId: ElementId, title: LanguageMapContentId, initial: TeachingChain, difficultyZeros: Int = 1)
  extends WorkbookInteractionElement[BlockchainInteractionFormat.type] {

  TeachingChain.validateDifficulty(difficultyZeros)
  override lazy val childrenOfThisElement = Nil
  override val defaultValue = initial

  override def validateState(value: TeachingChain): Unit = {
    validate(value);
    ()
  }

  private def validate(value: TeachingChain): TeachingChain = {
    require(value.blocks.size == initial.blocks.size, "Stored chain must preserve the exercise's block count")
    value
  }

  override val associatedFactory = BlockchainInteraction.factory

  def isCorrect(value: TeachingChain): Boolean =
    value.blocks.size == initial.blocks.size && value.validPrefixLength(difficultyZeros) == value.blocks.size
}

object BlockchainInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[BlockchainInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial", "difficultyZeros")

    override def finishSerialization(base: WorkbookElementSerializable, e: BlockchainInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial).withElementAddedAs("difficultyZeros", e.difficultyZeros)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, BlockchainInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        initial <- e.getElementAs[TeachingChain]("initial")
        difficultyZeros <- e.getElementAs[Int]("difficultyZeros")
      } yield BlockchainInteraction(e.elementId, title, initial, difficultyZeros)
  }
}
