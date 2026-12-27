package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, WorkbookInteractionScaffolder}
import it.evadid.workbook.interactions.programming.feedbackdemo.DemoTutorScaffolder
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingHintScaffolder
import it.evadid.vm.state.ProgrammingState
import upickle.default.ReadWriter

/** Persistable programming checks and the public task used for optional hints.
  * The runtime scaffolder is derived from these checks and the exercise's initial answer;
  * it is not another stored copy of the exercise. `sampleSolution` is a solution the hints may compare the answer with,
  * never shown to learners. `hints` chooses the scaffolder ([[HintScaffolding]]).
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
      case HintScaffolding.Standard => new ProgrammingHintScaffolder(
        ProgrammingHintScaffolder.Exercise(initProgram, availableGraders, sampleSolution), task)
      case HintScaffolding.DemoTutor => new DemoTutorScaffolder(initProgram, availableGraders, task)
    })
}
