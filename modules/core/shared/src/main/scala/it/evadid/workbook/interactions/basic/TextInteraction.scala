package it.evadid.workbook.interactions.basic

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.interactions.gpt.chat.TaskBriefing
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.ContentDisplay

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*
import it.evadid.workbook.abstractions.grading.{AcceptedAnswer, AcceptedAnswers, WorkbookInteractionGrader}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, HintCardScaffolder, WorkbookInteractionScaffolder}
import it.evadid.workbook.abstractions.{WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.gpt.{LlmChatScaffolder, TextInputLlmGrader}
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}
import upickle.default.*


/** A free text answer; a number answer is a [[NumberInteraction]]. With a `check`, the learner can check it as often as
  * they like against the accepted spellings
  * ([[TextAnswerGrader]]); with `llm`, an LLM grades it by criteria and answers the learner's questions about it in a
  * chat ([[LlmChatScaffolder]]); without either it is ungraded. Its `hintCards` are the author's hints, shown one after
  * another ([[HintCardScaffolder]]).
  */
case class TextInteraction(override val elementId: ElementId, check: Option[TextInteraction.TextCheck] = None,
    llm: Option[TextInteraction.LlmHelp] = None, hintCards: Seq[LanguageMapContentId] = Nil)
  extends WorkbookInteractionElement[TextInteractionFormat.type] {
  require(check.forall(TextInteraction.textsOnly), "A number answer is a NumberInteraction")

  override val associatedFactory = TextInteraction.factory
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List()
  override val defaultValue: String = ""
  override val gradingElements: Seq[WorkbookInteractionGrader[String, MessengerModel]] =
    check.map(TextAnswerGrader(_)).toSeq ++ llm.toSeq.flatMap(help => help.criteria.map(TextInputLlmGrader(help.task, help.solution, _)))
  override val scaffoldingElements: Seq[WorkbookInteractionScaffolder[String, MessengerModel, AdditionalInfoLlmScaffolding]] =
    llm.flatMap(help => help.hints.map(hints => LlmChatScaffolder[String, MessengerModel](TaskBriefing(WorkbookContent(help.task),
      Seq(WorkbookContent(hints.instructionForLlm)), hints.goodExampleInteractions.toSeq.sortBy(_._1.fullId)
        .map((answer, response) => WorkbookContent(answer) -> WorkbookContent(response)), solution = help.solution.map(WorkbookContent(_)))))).toList ++
      Option.when(hintCards.nonEmpty)(HintCardScaffolder(hintCards))
}

object TextInteraction {

  /** The text `prompt`, shown as `<id>-prompt`, followed by its free text answer `elementId`. */
  def question(prompt: LanguageMapContentId, elementId: ElementId, check: Option[TextCheck] = None,
      hintCards: Seq[LanguageMapContentId] = Nil, llm: Option[LlmHelp] = None): List[WorkbookElement] =
    List(ContentDisplay.prompt(elementId, prompt), TextInteraction(elementId, check, llm, hintCards))

  /** Whether `check` expects no number, as a text answer's check must (numbers are a [[NumberInteraction]]). */
  def textsOnly(check: TextCheck): Boolean = !AcceptedAnswers.expectsNumber(check.accepted)

  /** The `accepted` answers of a short answer and an optional `explanation` shown when the answer is right. */
  case class TextCheck(accepted: Seq[AcceptedAnswer], explanation: Option[LanguageMapContentId] = None) derives ReadWriter {
    require(accepted.exists(_.isGiven), "A checked text needs an accepted answer")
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
    override protected val constructorFieldOrder = List("elementId", "check", "llm", "hintCards")

    // A plain text is written with only its ID.
    override def finishSerialization(base: WorkbookElementSerializable, element: TextInteraction): WorkbookElementSerializable = {
      val checked = element.check.fold(base)(check => base.withElementAddedAs("check", check))
      val helped = element.llm.fold(checked)(llm => checked.withElementAddedAs("llm", llm))
      if element.hintCards.isEmpty then helped else helped.withElementAddedAs("hintCards", element.hintCards)
    }

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, TextInteraction] =
      for {
        check <- element.getOptionalElementAs[Option[TextCheck]]("check", None)
        llm <- element.getOptionalElementAs[Option[LlmHelp]]("llm", None)
        hintCards <- element.getOptionalElementAs[Seq[LanguageMapContentId]]("hintCards", Nil)
        texts <- Either.cond(check.forall(textsOnly), check,
          SerializedException("A number answer is a NumberInteraction"))
      } yield TextInteraction(element.elementId, texts, llm, hintCards)
  }
}
