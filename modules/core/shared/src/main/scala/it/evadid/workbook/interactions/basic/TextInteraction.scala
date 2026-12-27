package it.evadid.workbook.interactions.basic

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.gpt.{TextChatScaffolder, TextInputLlmGrader}
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*


/** A free text answer. With a `check`, the learner can check it as often as they like against the accepted spellings
  * ([[TextAnswerGrader]]); with `llm`, an LLM grades it by criteria and answers the learner's questions about it in a
  * chat ([[TextChatScaffolder]]); without either it is ungraded.
  */
case class TextInteraction(override val elementId: ElementId, check: Option[TextInteraction.TextCheck] = None,
    llm: Option[TextInteraction.LlmHelp] = None)
  extends WorkbookInteractionElement[TextInteractionFormat.type] {
  override val associatedFactory = TextInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
  override val defaultValue: String = ""
  override val gradingElements: Seq[WorkbookInteractionGrader[String, MessengerModel]] =
    check.map(TextAnswerGrader(_)).toSeq ++ llm.toSeq.flatMap(help => help.criteria.map(TextInputLlmGrader(help.task, help.solution, _)))
  override val scaffoldingElements: Seq[TextChatScaffolder] =
    llm.flatMap(help => help.hints.map(TextChatScaffolder(help.task, help.solution, _))).toList
}

object TextInteraction {

  /** The `accepted` spellings of a short answer and an optional `explanation` shown with every check's result. */
  case class TextCheck(accepted: Seq[String], explanation: Option[LanguageMapContentId] = None) derives ReadWriter {
    require(accepted.exists(_.trim.nonEmpty), "A checked text needs an accepted answer")
  }

  /** What an LLM reads besides the answer: an instruction for it and example answers with the response each should get. */
  case class ContentForLlmInteraction(instructionForLlm: LanguageMapContentId,
      goodExampleInteractions: Map[LanguageMapContentId, LanguageMapContentId]) derives ReadWriter

  /** The LLM's help with a text: the `task` and optional `solution` it reads, the `hints` for its chat with the learner
    * and the `criteria` it grades by, one grader each. The learner never sees the solution or the instructions.
    */
  case class LlmHelp(task: LanguageMapContentId, solution: Option[LanguageMapContentId] = None,
      hints: Option[ContentForLlmInteraction] = None, criteria: Seq[ContentForLlmInteraction] = Nil) derives ReadWriter {
    require(hints.nonEmpty || criteria.nonEmpty, "LLM help needs hints or criteria")
  }

  val factory: WorkbookElementFactory.SimpleWorkbookElementFactory[TextInteraction] = new WorkbookElementFactory.SimpleWorkbookElementFactory[TextInteraction] {
    override protected val constructorFieldOrder = List("elementId", "check", "llm")

    // A plain text is written with only its ID.
    override def finishSerialization(base: WorkbookElementSerializable, element: TextInteraction): WorkbookElementSerializable = {
      val checked = element.check.fold(base)(check => base.withElementAddedAs("check", check))
      element.llm.fold(checked)(llm => checked.withElementAddedAs("llm", llm))
    }

    override def finishDeserialization(element: WorkbookElementSerializable): TextInteraction =
      TextInteraction(element.elementId, element.getOptionalElementAs[Option[TextCheck]]("check", None),
        element.getOptionalElementAs[Option[LlmHelp]]("llm", None))
  }
}
