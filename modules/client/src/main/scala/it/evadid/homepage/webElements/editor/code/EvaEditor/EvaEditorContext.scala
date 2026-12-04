package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror.CodeMirrorEditor
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.{ProgramAnalyzer, ProgramRunState}

/** Everything a language editor receives from Eva besides the answer: the page environment, Eva's appearance,
  * the last failed conversion, which editors mark in their source, the latest conversion analysis of what a forced
  * commit writes ([[EvaCommitControls]]), whose reading changes the structure editors note in their gutters and class
  * diagram, and the requests to commit drafts (before a language switch, grading or running). `runMain` runs the answer
  * from one of its main methods, chosen in an editor by its green flag, and shows the run; none without a way to run it.
  * `run` is whether what running executes (the answer as committing the drafts first writes it) can run
  * ([[ProgramRunState]]): Run, the green flags and `runMain` follow it. `analyzer` is Eva's, which its editors share.
  */
final case class EvaEditorContext(
    environment: EvaEditorEnvironment,
    appearance: EditorAppearance,
    conversionMarker: Signal[Option[EvaConversionFailure]],
    conversion: Signal[Option[EvaConversionController.Analysed]] = Val(None),
    commitRequests: EventStream[Unit] = EventStream.empty,
    runMain: Option[it.evadid.vm.conversion.layer.StructurePath => Unit] = None,
    run: Signal[ProgramRunState] = Val(ProgramRunState.Runnable(None)),
    analyzer: ProgramAnalyzer = ProgramAnalyzer.shared
) {
  def labels: EvaEditorLabels = environment.labels
  def logger: it.evadid.util.logging.Logger = environment.logger
  def loading: Signal[String] = labels.loading

  /** The failed conversion's location in a source editor, explained in the page language. */
  def conversionDiagnostics: Signal[Seq[CodeMirrorEditor.Diagnostic]] =
    conversionMarker.combineWith(labels.conversion, environment.humanLanguage).map((failure, texts, human) =>
      failure.toSeq.flatMap(value => CodeMirrorEditor.mark(value.error, texts.describe(value, human))))
}
