package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, HintCardScaffolder, WorkbookInteractionScaffolder}
import it.evadid.workbook.interactions.programming.feedbackdemo.DemoTutorScaffolder
import it.evadid.workbook.interactions.gpt.LlmChatScaffolder
import it.evadid.workbook.interactions.gpt.chat.TaskBriefing
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.state.ProgrammingState
import upickle.default.ReadWriter

/** Persistable programming checks and the public task used for optional hints.
  * The runtime scaffolder is derived from the task, the exercise's initial answer and `sampleSolution`, a solution the
  * hints may compare the answer with, never shown to learners; it is not another stored copy of the exercise.
  * `hints` chooses the scaffolder ([[HintScaffolding]]); `hintCards` are the author's hint cards, offered beside it
  * ([[HintCardScaffolder]]).
  */
final case class ProgrammingGraders(
    availableGraders: Seq[ProgrammingTestGrader] = Seq.empty,
    hintTask: Option[LanguageMapContentId] = None,
    sampleSolution: Option[ProgrammingState] = None,
    hints: HintScaffolding = HintScaffolding.Standard,
    hintCards: Seq[LanguageMapContentId] = Nil
) derives ReadWriter {
  /** The scaffolders of an exercise starting from `initProgram`; `details` are the texts of its task besides `hintTask`,
    * which the AI hints read as well.
    */
  def scaffoldersFor(initProgram: ProgrammingState, details: Seq[WorkbookContent] = Nil):
  Seq[WorkbookInteractionScaffolder[ProgrammingState, AdditionalProgrammingTestInfo, AdditionalInfoLlmScaffolding]] =
    hintTask.map(task => hints match {
      case HintScaffolding.Standard => LlmChatScaffolder[ProgrammingState, AdditionalProgrammingTestInfo](TaskBriefing(
        if details.isEmpty then WorkbookContent(task) else WorkbookContent.CombinedContent(WorkbookContent(task) +: details),
        template = Some(ProgrammingGraders.code(initProgram)), solution = sampleSolution.map(ProgrammingGraders.code)))
      case HintScaffolding.DemoTutor => new DemoTutorScaffolder(initProgram, availableGraders, task)
    }).toList ++ Option.when(hintCards.nonEmpty)(HintCardScaffolder(hintCards))
}

object ProgrammingGraders {
  /** A program as the chat's LLM reads it ([[ProgrammingState.discussedSource]]). */
  private def code(program: ProgrammingState): WorkbookContent = {
    val (language, source) = ProgrammingState.discussedSource(program)
    WorkbookContent.code(language, source)
  }
}
