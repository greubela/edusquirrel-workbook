package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.user.FractionalCodeEditorConfig
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramTraceSource, RequestedAnnotation}
import it.evadid.vm.simulation.python.ProgramSteps
import it.evadid.core.util.logging.Logger
import it.evadid.workbook.history.AnswerNavigation
import it.evadid.vm.state.ProgrammingState

/** What the surrounding page supplies to Eva and, through [[EvaEditorContext]], to every language editor: logging,
  * labels and the display language; the answer carries its libraries itself. `mode` says whether Eva edits the answer
  * of a configured exercise or stands alone ([[EditorMode]]); project downloads are named after the exercise's id (or
  * `program`) and the date. `trace` runs the answer for the program output tab; without it, Eva
  * has no such tab. `steps` runs it line by line for the debugger ([[debug.ProgramDebugger]]); without it, no editor
  * offers one. `history` is the answer's history in the interaction controller, which owns the exercise's default
  * answer: the console's reset, back, forward and latest restore earlier answers through it; `startingAnswer` is that
  * default answer, whose libraries are the ones an import may depend
  * on (without it, the current answer's). Editors that keep drafts ([[EvaCommitControls]]) write commits leaving drafts to
  * `partialAnswer` (the answer as a MINOR change; Eva's answer without one) and commit everything on
  * `commitRequests` (before grading or running). An opened Python answer whose module code sits on both sides of a
  * class is saved once in definition order as `temporaryAnswer` (a TEMPORARY change; without one it is not reordered).
  * The structure editors observe and change `structureEditorConfig`: in the workbook a view of the user's configuration
  * ([[it.evadid.core.datastructures.user.UserConfig]]), so their settings and view stay across exercises; standalone
  * Eva's own.
  */
final case class EvaEditorEnvironment(logger: Logger, labels: EvaEditorLabels, humanLanguage: Signal[HumanLanguage],
    mode: EditorMode = EditorMode.Standalone(),
    trace: Option[ProgramTraceSource] = None,
    steps: Option[RequestedAnnotation[ProgramSteps]] = None,
    history: Option[EvaEditorEnvironment.AnswerHistory] = None,
    startingAnswer: Option[ProgrammingState] = None,
    partialAnswer: Option[Var[ProgrammingState]] = None,
    temporaryAnswer: Option[Var[ProgrammingState]] = None,
    commitRequests: EventStream[Unit] = EventStream.empty,
    structureEditorConfig: Var[FractionalCodeEditorConfig] = Var(FractionalCodeEditorConfig.Default))

object EvaEditorEnvironment {
  /** Where the answer stands in its history ([[AnswerNavigation]]), and the request to restore where a choice leads. */
  final case class AnswerHistory(navigation: Signal[AnswerNavigation[ProgrammingState]],
      navigate: (AnswerNavigation[ProgrammingState] => Option[AnswerNavigation.Target[ProgrammingState]]) => Unit)
}
