package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.structure.{ExerciseSelection, LevelVariants, WorkbookLevel}

/** How far a learner has got with an interaction ([[InteractionReport.progress]]), ordered from least to most; a task
  * shows [[InteractionProgress.ofTask]] of its interactions.
  */
enum InteractionProgress {
  case NotInteracted, Interacted, CorrectByAi, Correct

  /** Whether the answer counts as correct, by the tests or by an AI's assessment. */
  def correct: Boolean = this == CorrectByAi || this == Correct
}

object InteractionProgress {
  /** The progress of `task`, a [[it.evadid.workbook.elements.structure.WorkbookSection.tasks section's task]], from
    * its interactions' `progresses` at `level` in order (`GradedPart.in`): an exercise selection's by [[ofSelection]],
    * a task per level's as its `level` variant's, any other's by [[ofTask]].
    */
  def of(task: WorkbookElement, level: WorkbookLevel, progresses: Seq[InteractionProgress]): InteractionProgress = task match {
    case selection: ExerciseSelection => ofSelection(selection.required, progresses)
    case variants: LevelVariants => of(variants.variant(level), level, progresses)
    case _ => ofTask(progresses)
  }

  /** A selection's progress from its exercises': correct once at least `required` of them are (an optional one, with
    * `required` 0, once any is), by the tests where that many are correct by them, else by an AI; interacted once any is
    * answered.
    */
  def ofSelection(required: Int, progresses: Seq[InteractionProgress]): InteractionProgress = {
    val needed = math.max(required, 1)
    if progresses.count(_ == Correct) >= needed then Correct
    else if progresses.count(_.correct) >= needed then CorrectByAi
    else if progresses.exists(_ != NotInteracted) then Interacted
    else NotInteracted
  }

  /** A task's progress from its interactions': correct (by an AI where one of them is only that) once all are, else
    * interacted once any is answered, so that a partly solved task does not look untouched; without interactions none.
    */
  def ofTask(progresses: Seq[InteractionProgress]): InteractionProgress = {
    val least = progresses.minByOption(_.ordinal).getOrElse(NotInteracted)
    if least == NotInteracted && progresses.exists(_ != NotInteracted) then Interacted else least
  }
}
