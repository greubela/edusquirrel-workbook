package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.workbook.session.user.FractionalCodeEditorConfig
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.code.eva.program.ProgramTraceSource
import it.evadid.homepage.webElements.editor.code.eva.debug.SteppedRuns
import it.evadid.core.util.logging.Logger
import it.evadid.homepage.webElements.editor.AnswerHistory
import it.evadid.vm.execution.{ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.state.ProgrammingState

import scala.concurrent.Future

/** What the surrounding page supplies to Eva and, through [[EvaEditorContext]], to every language editor: logging,
  * labels and the display language; the answer carries its libraries itself. `mode` says whether Eva edits the answer
  * of a configured exercise or stands alone ([[EditorMode]]); project downloads are named after the exercise's id (or
  * `program`) and the date. `trace` runs the answer for the program output tab; without it, Eva
  * has no such tab. `steps` runs it line by line for the debugger ([[debug.ProgramDebugger]]); without it, no editor
  * offers one. `runProgram` runs a program that is no answer, the live mode's ([[live.LiveBench]]); without it, no editor
  * offers one. `history` is the answer's history in the interaction controller, which owns the exercise's default
  * answer: the toolbar's history buttons restore earlier answers through it; `startingAnswer` is that
  * default answer, whose libraries are the ones an import may depend
  * on (without it, the current answer's). Editors that keep drafts ([[EvaCommitControls]]) write commits leaving drafts to
  * `partialAnswer` (the answer as a MINOR change; Eva's answer without one) and commit everything on
  * `commitRequests` (before grading or running). An opened Python answer whose module code sits on both sides of a
  * class is saved once in definition order as `temporaryAnswer` (a TEMPORARY change; without one it is not reordered). A conversion
  * that changes nothing but the language, as when Eva opens in the workbook's, is written to `convertedAnswer` (without
  * one, as the student's own change), which keeps a program the student has not answered yet unanswered.
  * The structure editors observe and change `structureEditorConfig`: in the workbook a view of the user's configuration
  * ([[it.evadid.workbook.session.user.UserConfig]]), so their settings and view stay across exercises; standalone
  * Eva's own. `openSettings` shows the user's settings page, to which a failed run links for how to run; without it
  * (standalone Eva) there is no link.
  */
final case class EvaEditorEnvironment(logger: Logger, labels: EvaEditorLabels, humanLanguage: Signal[HumanLanguage],
    mode: EditorMode = EditorMode.Standalone(),
    trace: Option[ProgramTraceSource] = None,
    steps: Option[SteppedRuns] = None,
    runProgram: Option[(ProgrammingState, ProgramRunRequest) => Future[ProgramRunRecord]] = None,
    history: Option[AnswerHistory[ProgrammingState]] = None,
    startingAnswer: Option[ProgrammingState] = None,
    partialAnswer: Option[Var[ProgrammingState]] = None,
    temporaryAnswer: Option[Var[ProgrammingState]] = None,
    convertedAnswer: Option[Var[ProgrammingState]] = None,
    commitRequests: EventStream[Unit] = EventStream.empty,
    structureEditorConfig: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default),
    openSettings: Option[Observer[Unit]] = None)
