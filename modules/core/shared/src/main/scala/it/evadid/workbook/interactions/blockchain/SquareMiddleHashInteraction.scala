package it.evadid.workbook.interactions.blockchain

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.abstractions.InteractionFormat.SquareMiddleHashInteractionFormat

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.workbook.interactions.blockchain.*
import it.evadid.workbook.abstractions.grading.ImmediateVerdictGrader
import upickle.default.*
import upickle.implicits.key

sealed trait SquareMiddleHashTask derives ReadWriter

@key("ExploreSquareMiddleHash")
case class ExploreSquareMiddleHash() extends SquareMiddleHashTask derives ReadWriter

@key("FindHashCollision")
case class FindHashCollision() extends SquareMiddleHashTask derives ReadWriter

@key("FindHashPreimage")
case class FindHashPreimage(target: String) extends SquareMiddleHashTask derives ReadWriter {
  require(target.matches("[0-9]{2}"), "A target hash must contain exactly two decimal digits")
}

case class SquareMiddleHashAnswer(first: String = "", second: String = "") derives ReadWriter {
  require(first.length <= SquareMiddleHash.maxInputDigits && second.length <= SquareMiddleHash.maxInputDigits,
    "Stored hash input is too long")
}

case class SquareMiddleHashInteraction(elementId: ElementId, title: LanguageMapContentId,
    task: SquareMiddleHashTask = ExploreSquareMiddleHash(), initial: SquareMiddleHashAnswer = SquareMiddleHashAnswer())
  extends WorkbookInteractionElement[SquareMiddleHashInteractionFormat.type] {

  override lazy val childrenOfThisElement = Nil
  override val defaultValue = initial

  override val associatedFactory = SquareMiddleHashInteraction.factory

  def results(answer: SquareMiddleHashAnswer): Seq[Option[SquareMiddleHashResult]] = task match {
    case _: FindHashPreimage => List(SquareMiddleHash.parse(answer.first))
    case _ => List(SquareMiddleHash.parse(answer.first), SquareMiddleHash.parse(answer.second))
  }

  /** Exploring is ungraded; a collision or preimage search is checked on every change. */
  override val gradingElements: Seq[ImmediateVerdictGrader[SquareMiddleHashAnswer]] = task match {
    case ExploreSquareMiddleHash() => Nil
    case FindHashCollision() => List(HashCollisionGrader())
    case FindHashPreimage(target) => List(HashPreimageGrader(target))
  }
}

object SquareMiddleHashInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[SquareMiddleHashInteraction] {
    override protected val constructorFieldOrder = List("elementId", "title", "task", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: SquareMiddleHashInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("task", e.task).withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, SquareMiddleHashInteraction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        task <- e.getElementAs[SquareMiddleHashTask]("task")
        initial <- e.getElementAs[SquareMiddleHashAnswer]("initial")
      } yield SquareMiddleHashInteraction(e.elementId, title, task, initial)
  }
}
