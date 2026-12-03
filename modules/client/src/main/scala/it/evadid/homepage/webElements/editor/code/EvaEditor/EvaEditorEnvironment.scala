package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.util.logging.Logger

/** What the surrounding page supplies to Eva and, through [[EvaEditorContext]], to every language editor: logging,
  * labels, the display language and the libraries the exercise provides (`programming`), in which conversions,
  * analyses and runs read the answer. Project downloads are named after `projectName` (the exercise id) and the date.
  * `trace` runs the answer for the program output tab; without it, Eva has no such tab. `resetToDefault` records
  * a manual reset through the interaction controller, which owns the exercise's default answer. Editors that keep
  * drafts ([[EvaCommitControls]]) write commits leaving drafts to `partialAnswer` (the answer as a MINOR change; Eva's
  * answer without one) and commit everything on `commitRequests` (before grading or running).
  */
final case class EvaEditorEnvironment(logger: Logger, labels: EvaEditorLabels, humanLanguage: Signal[HumanLanguage],
    programming: ProgrammingEnvironment, projectName: String = "program",
    trace: Option[it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource] = None,
    resetToDefault: Option[() => Unit] = None,
    partialAnswer: Option[Var[it.evadid.workbook.interactions.programming.state.ProgrammingState]] = None,
    commitRequests: EventStream[Unit] = EventStream.empty)
