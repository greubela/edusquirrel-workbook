package it.evadid.workbook.interactions.blockchain

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*

import it.evadid.workbook.abstractions.InteractionFormat.*
import upickle.implicits.key

sealed trait BlockchainTask derives ReadWriter

/** Trying out the simulation, ungraded. */
@key("ExploreChain")
case class ExploreChain() extends BlockchainTask derives ReadWriter

/** The first `filledBlocks` blocks hold data and every block is mined ([[MinedChainGrader]]). */
@key("MineChain")
case class MineChain(filledBlocks: Int) extends BlockchainTask derives ReadWriter {
  require(filledBlocks >= 1 && filledBlocks <= TeachingChain.maxBlocks, "A mining task fills one to eight blocks")
}

case class BlockchainInteraction(elementId: ElementId, title: LanguageMapContentId, initial: TeachingChain, difficultyZeros: Int = 1,
    task: BlockchainTask = ExploreChain())
  extends WorkbookInteractionElement[BlockchainInteractionFormat.type] {

  TeachingChain.validateDifficulty(difficultyZeros)
  task match {
    case MineChain(filledBlocks) => require(filledBlocks <= initial.blocks.size, "A mining task fills at most the chain's blocks")
    case ExploreChain() => ()
  }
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

  /** Exploring is ungraded; a mining task is checked on every change. */
  override val gradingElements: Seq[MinedChainGrader] = task match {
    case ExploreChain() => Nil
    case MineChain(filledBlocks) => List(MinedChainGrader(filledBlocks, difficultyZeros))
  }
}

object BlockchainInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[BlockchainInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "initial", "difficultyZeros", "task")

    override def finishSerialization(base: WorkbookElementSerializable, e: BlockchainInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("initial", e.initial).withElementAddedAs("difficultyZeros", e.difficultyZeros)
        .withElementAddedAs("task", e.task)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, BlockchainInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        initial <- e.getElementAs[TeachingChain]("initial")
        difficultyZeros <- e.getElementAs[Int]("difficultyZeros")
        task <- e.getOptionalElementAs[BlockchainTask]("task", ExploreChain())
      } yield BlockchainInteraction(e.elementId, title, initial, difficultyZeros, task)
  }
}
