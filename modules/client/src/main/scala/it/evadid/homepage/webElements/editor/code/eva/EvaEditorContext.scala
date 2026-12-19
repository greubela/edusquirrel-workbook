package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.editor.code.EditorMode
import it.evadid.homepage.webElements.editor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.eva.program.{ProgramRunState, RequestedAnnotation}
import it.evadid.homepage.control.analysis.ProgramAnalyzer
import it.evadid.vm.execution.python.ProgramSteps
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
  * commit button normalized and how, for Eva's notices row. `analyzer` is Eva's, which its editors share.
  * `languageSwitches` are Eva's tab switches by language, each showing the answer in that language with a definition
  * selected ([[EditorMode.switchLanguageCallback]]), read when an editor is created; `target` is the language and
  * definition the last such switch chose. `debugger` is Eva's debugging, which a tab offering a debugger shows instead of
  * its editor ([[debug.DebuggableEditor]]); none without a way to record steps ([[EvaEditorEnvironment.steps]]).
  */
final case class EvaEditorContext(
    environment: EvaEditorEnvironment,
    appearance: EditorAppearance,
    conversionMarker: Signal[Option[EvaConversionFailure]],
    conversion: Signal[Option[EvaConversionController.Analysed]] = Val(None),
    commitRequests: EventStream[Unit] = EventStream.empty,
    runMain: Option[StructurePath => Unit] = None,
    run: Signal[ProgramRunState.Shown] = Val(ProgramRunState.Shown.ready),
    normalized: (ProgrammingState, Normalization) => Unit = (_, _) => (),
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared,
    languageSwitches: () => Map[ProgrammingLanguage, StructurePath => Unit] = () => Map.empty,
    target: Signal[Option[EvaEditorContext.ShownIn]] = Val(None),
    debugger: Option[EvaEditorContext.Debugger] = None
) {
  /** How an editor Eva creates now is used: the page's mode with Eva's current tab switches. */
  def mode: EditorMode = environment.mode.withSwitchLanguageCallback(languageSwitches())

  def labels: EvaEditorLabels = environment.labels

  def logger: Logger = environment.logger

  def loading: Signal[String] = labels.loading

  /** The failed conversion's location in a source editor, explained in the page language. */
  def conversionDiagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    conversionMarker.combineWith(labels.conversion).map((failure, texts) =>
      failure.toSeq.flatMap(value => CodeMirrorEditor.mark(value.error, texts.describe(value))))
}

object EvaEditorContext {
  /** The answer shown in `language` with the definition `target` selected there (`StructurePath.program`: the whole
    * program), as a language switch of [[EvaEditor.showLanguage]] chose.
    */
  final case class ShownIn(language: ProgrammingLanguage, target: StructurePath)

  /** Whether the selected tab shows its debugger instead of its editor (`show` switches), and the steps it shows. */
  final case class Debugger(shown: Signal[Boolean], show: Boolean => Unit, steps: RequestedAnnotation[ProgramSteps])
}
