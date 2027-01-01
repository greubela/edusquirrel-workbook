package it.evadid.workbook.reports

import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.structure.{ExerciseSelection, LevelVariants, WorkbookLevel}

/** How far a learner has got with an interaction ([[InteractionReport.progress]]), ordered from least to most; a task
  * shows [[InteractionProgress.ofTask]] of its interactions.
  */
enum InteractionProgress {
  case NotInteracted, Interacted, Incorrect, PartiallyCorrect, RequiredCorrect, CorrectByAi, Correct

  /** Whether there is anything to report: an answer other than the start, or a start that passed its tests. */
  def started: Boolean = this != NotInteracted

  /** Whether the answer counts as solved: every required test passed, by the tests or by an AI's assessment. */
  def correct: Boolean = ordinal >= RequiredCorrect.ordinal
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

  /** A selection's progress from its exercises': that of its `required`-th best exercise (an optional one, with
    * `required` 0, of its best), so that it is solved once that many are; interacted once any is answered.
    */
  def ofSelection(required: Int, progresses: Seq[InteractionProgress]): InteractionProgress =
    reached(math.max(required, 1), progresses)

  /** A task's progress from its interactions': the least of them (solved, by an AI where one of them is only that,
    * once all are), but interacted once any is answered, so that a partly solved task does not look untouched; without
    * interactions none.
    */
  def ofTask(progresses: Seq[InteractionProgress]): InteractionProgress = reached(progresses.size, progresses)

  /** The progress at least `count` of `progresses` reached; interacted rather than untouched once any is answered. */
  private def reached(count: Int, progresses: Seq[InteractionProgress]): InteractionProgress = {
    val least = progresses.sortBy(-_.ordinal).lift(count - 1).getOrElse(NotInteracted)
    if !least.started && progresses.exists(_.started) then Interacted else least
  }
}
