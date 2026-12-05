package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.util.logging.Logger

/** What the surrounding page supplies to Eva and, through [[EvaEditorContext]], to every language editor: logging,
  * labels and the display language; the answer carries its libraries itself. `mode` says whether Eva edits the answer
  * of a configured exercise or stands alone ([[EditorMode]]); project downloads are named after the exercise's id (or
  * `program`) and the date. `trace` runs the answer for the program output tab; without it, Eva
  * has no such tab. `resetToDefault` records a manual reset through the interaction controller, which owns the
  * exercise's default answer; `startingAnswer` is that default answer, whose libraries are the ones an import may depend
  * on (without it, the current answer's). Editors that keep drafts ([[EvaCommitControls]]) write commits leaving drafts to
  * `partialAnswer` (the answer as a MINOR change; Eva's answer without one) and commit everything on
  * `commitRequests` (before grading or running). An opened Python answer whose module code sits on both sides of a
  * class is saved once in definition order as `temporaryAnswer` (a TEMPORARY change; without one it is not reordered).
  */
final case class EvaEditorEnvironment(logger: Logger, labels: EvaEditorLabels, humanLanguage: Signal[HumanLanguage],
    mode: it.evadid.homepage.webElements.editor.code.EditorMode = it.evadid.homepage.webElements.editor.code.EditorMode.Standalone(),
    trace: Option[it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramTraceSource] = None,
    resetToDefault: Option[() => Unit] = None,
    startingAnswer: Option[it.evadid.workbook.interactions.programming.state.ProgrammingState] = None,
    partialAnswer: Option[Var[it.evadid.workbook.interactions.programming.state.ProgrammingState]] = None,
    temporaryAnswer: Option[Var[it.evadid.workbook.interactions.programming.state.ProgrammingState]] = None,
    commitRequests: EventStream[Unit] = EventStream.empty)
