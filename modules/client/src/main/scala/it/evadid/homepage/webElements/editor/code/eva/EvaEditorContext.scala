package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.homepage.control.singletons.PageWorkers
import it.evadid.vm.diagnostics.Diagnostic
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.code.eva.program.ProgramRunState
import it.evadid.workbook.interactions.programming.forms.ProgramForms
import it.evadid.homepage.webElements.editor.code.eva.debug.SteppedRuns
import it.evadid.homepage.webElements.editor.code.eva.live.LiveSession
import it.evadid.core.util.logging.Logger
import it.evadid.vm.conversion.Normalization
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.conversion.layer.StructurePath

/** Everything a language editor receives from Eva besides the answer: the page environment, Eva's appearance,
  * the last failed conversion, which editors mark in their source, the latest conversion analysis of what a forced
  * commit writes ([[EvaCommitControls]]), whose reading changes the structure editors note in their gutters and class
  * diagram, and the requests to commit drafts (before a language switch, grading or running). `runMain` runs the answer
  * from one of its main methods, chosen in an editor by its green flag, and shows the run; none without a way to run it.
  * `run` is whether what running executes (the answer as committing the drafts first writes it) can run
  * ([[ProgramRunState]]): Run, the green flags and `runMain` follow it. `normalized` is told the answer an editor's
  * commit button normalized and how, for Eva's notices row. `forms` is Eva's, which its editors share.
  * `languageSwitches` are Eva's tab switches by language, each showing the answer in that language with a definition
  * selected ([[EditorMode.switchLanguageCallback]]), read when an editor is created; `target` is the language and
  * definition the last such switch chose. `views` are the views a tab may show instead of
  * its editor ([[EditorViews]]).
  */
final case class EvaEditorContext(
    environment: EvaEditorEnvironment,
    appearance: EditorAppearance,
    conversionMarker: Signal[Option[Diagnostic]],
    conversion: Signal[Option[EvaConversionController.Analysed]] = Val(None),
    commitRequests: EventStream[Unit] = EventStream.empty,
    runMain: Option[StructurePath => Unit] = None,
    run: Signal[ProgramRunState.Shown] = Val(ProgramRunState.Shown.ready),
    normalized: (ProgrammingState, Normalization) => Unit = (_, _) => (),
    forms: ProgramForms = PageWorkers.programForms,
    languageSwitches: () => Map[ProgrammingLanguage, StructurePath => Unit] = () => Map.empty,
    target: Signal[Option[EvaEditorContext.ShownIn]] = Val(None),
    views: EvaEditorContext.Views = EvaEditorContext.Views()
) {
  /** How an editor Eva creates now is used: the page's mode with Eva's current tab switches. */
  def mode: EditorMode = environment.mode.withSwitchLanguageCallback(languageSwitches())

  def labels: EvaEditorLabels = environment.labels

  def logger: Logger = environment.logger

  def loading: Signal[String] = labels.loading

  /** Why the last conversion failed, explained in the page language, for a source editor to mark where it names a place. */
  def conversionFailure: Signal[Option[(Diagnostic, String)]] =
    conversionMarker.combineWith(labels.conversion).map((failure, texts) => failure.map(found => found -> texts.describe(found)))
}

object EvaEditorContext {
  /** The answer shown in `language` with the definition `target` selected there (`StructurePath.program`: the whole
    * program), as a language switch of [[EvaEditor.showLanguage]] chose.
    */
  final case class ShownIn(language: ProgrammingLanguage, target: StructurePath)

  /** Which view the selected tab shows (`show` switches), and what the views besides the editor need: the debugger's
    * `steps`, none without a way to record them ([[EvaEditorEnvironment.steps]]), and the `live` mode's session, none
    * without a way to run its programs ([[EvaEditorEnvironment.runProgram]]).
    */
  final case class Views(shown: Signal[EditorView] = Val(EditorView.Edit), show: EditorView => Unit = _ => (),
      steps: Option[SteppedRuns] = None, live: Option[LiveSession] = None)
}
