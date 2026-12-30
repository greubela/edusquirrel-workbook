package it.evadid.workbook.interactions.blockchain

import it.evadid.core.util.error.SerializedException

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import it.evadid.core.util.crypto.Sha256
import upickle.default.*

import it.evadid.workbook.abstractions.InteractionFormat.*
import upickle.implicits.key

sealed trait Sha256Task derives ReadWriter

@key("CompareSha256")
case class CompareSha256() extends Sha256Task derives ReadWriter

@key("FindSha256Prefix")
case class FindSha256Prefix(zeros: Int = 1) extends Sha256Task derives ReadWriter {
  require(zeros >= 1 && zeros <= 4, "Teaching challenges allow one to four leading hexadecimal zeros")
}

case class Sha256Answer(first: String = "", second: String = "") derives ReadWriter {
  require(first.length <= Sha256Interaction.maxTextLength && second.length <= Sha256Interaction.maxTextLength,
    "SHA-256 exercise input is too long")
}

case class Sha256Interaction(elementId: ElementId, title: LanguageMapContentId,
    task: Sha256Task = CompareSha256(), initial: Sha256Answer = Sha256Answer())
  extends WorkbookInteractionElement[Sha256InteractionFormat.type] {

  override lazy val childrenOfThisElement = Nil
  override val defaultValue = initial

  override val associatedFactory = Sha256Interaction.factory

  def hashes(answer: Sha256Answer): Seq[String] = task match {
    case CompareSha256() => List(Sha256.text(answer.first), Sha256.text(answer.second))
    case _: FindSha256Prefix => List(Sha256.text(answer.first))
  }

  /** Comparing is ungraded; a prefix search is checked on every change. */
  override val gradingElements: Seq[Sha256PrefixGrader] = task match {
    case CompareSha256() => Nil
    case FindSha256Prefix(zeros) => List(Sha256PrefixGrader(zeros))
  }
}

object Sha256Interaction {

  val maxTextLength = 4096
  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[Sha256Interaction] {
    override protected val constructorFieldOrder = List("elementId", "title", "task", "initial")

    override def finishSerialization(base: WorkbookElementSerializable, e: Sha256Interaction): WorkbookElementSerializable =
      base.withElementAddedAs("title", e.title).withElementAddedAs("task", e.task).withElementAddedAs("initial", e.initial)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, Sha256Interaction] =
      for {
        title <- e.getElementAs[LanguageMapContentId]("title")
        task <- e.getElementAs[Sha256Task]("task")
        initial <- e.getElementAs[Sha256Answer]("initial")
      } yield Sha256Interaction(e.elementId, title, task, initial)
  }
}
