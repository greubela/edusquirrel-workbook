package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, WorkbookInteractionScaffolder}
import it.evadid.workbook.interactions.programming.feedbackdemo.DemoTutorScaffolder
import it.evadid.workbook.interactions.gpt.LlmChatScaffolder
import it.evadid.workbook.interactions.gpt.chat.TaskBriefing
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.state.ProgrammingState
import upickle.default.ReadWriter

/** Persistable programming checks and the public task used for optional hints.
  * The runtime scaffolder is derived from the task, the exercise's initial answer and `sampleSolution`, a solution the
  * hints may compare the answer with, never shown to learners; it is not another stored copy of the exercise.
  * `hints` chooses the scaffolder ([[HintScaffolding]]).
  */
final case class ProgrammingGraders(
    availableGraders: Seq[ProgrammingTestGrader] = Seq.empty,
    hintTask: Option[LanguageMapContentId] = None,
    sampleSolution: Option[ProgrammingState] = None,
    hints: HintScaffolding = HintScaffolding.Standard
) derives ReadWriter {
  def scaffolderFor(initProgram: ProgrammingState):
  Option[WorkbookInteractionScaffolder[ProgrammingState, AdditionalProgrammingTestInfo, AdditionalInfoLlmScaffolding]] =
    hintTask.map(task => hints match {
      case HintScaffolding.Standard => LlmChatScaffolder[ProgrammingState, AdditionalProgrammingTestInfo](TaskBriefing(WorkbookContent(task),
        template = Some(ProgrammingGraders.code(initProgram)), solution = sampleSolution.map(ProgrammingGraders.code)))
      case HintScaffolding.DemoTutor => new DemoTutorScaffolder(initProgram, availableGraders, task)
    })
}

object ProgrammingGraders {
  /** A program as the chat's LLM reads it ([[ProgrammingState.discussedSource]]). */
  private def code(program: ProgrammingState): WorkbookContent = {
    val (language, source) = ProgrammingState.discussedSource(program)
    WorkbookContent.code(language, source)
  }
}
