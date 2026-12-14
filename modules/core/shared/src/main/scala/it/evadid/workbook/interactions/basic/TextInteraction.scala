package it.evadid.workbook.interactions.basic

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.UpdateImportance.{MAJOR, MINOR}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*


/** A free text answer. With a `check`, the learner can check it as often as they like against the accepted spellings
  * ([[TextAnswerGrader]]); without one it is ungraded.
  */
case class TextInteraction(override val elementId: String, check: Option[TextInteraction.TextCheck] = None)
    extends WorkbookInteractionElement[TextInteractionFormat.type] {
  override val associatedFactory = TextInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
  override val defaultValue: String = ""
  override val gradingElements: Seq[TextAnswerGrader] = check.map(TextAnswerGrader(_)).toSeq
}

object TextInteraction {

  /** The `accepted` spellings of a short answer and an optional `explanation` shown with every check's result. */
  case class TextCheck(accepted: Seq[String], explanation: Option[LanguageMapContentId] = None) derives ReadWriter {
    require(accepted.exists(_.trim.nonEmpty), "A checked text needs an accepted answer")
  }

  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[TextInteraction] = new WorkbookElementFactory.SimpleWorkbookElementFactory[TextInteraction] {
    override protected val constructorFieldOrder = List("elementId", "check")

    // An unchecked text is written as before checks existed: only its ID.
    override def finishSerialization(base: WorkbookElementSerializable, element: TextInteraction): WorkbookElementSerializable =
      element.check.fold(base)(check => base.withElementAddedAs("check", check))

    override def finishDeserialization(element: WorkbookElementSerializable): TextInteraction =
      TextInteraction(element.elementId, element.getOptionalElementAs[Option[TextCheck]]("check", None))
  }

  /** How a text field commits its draft into the answer: automatically after a pause in typing as a MINOR step, else
    * (leaving the field, Ctrl+S, a commit request, hiding the page, unmounting) as a MAJOR one, which also upgrades an
    * answer an automatic commit already wrote.
    */
  enum Commit(val importance: UpdateImportance) {
    case Automatic extends Commit(MINOR)
    case Explicit extends Commit(MAJOR)
  }
}
