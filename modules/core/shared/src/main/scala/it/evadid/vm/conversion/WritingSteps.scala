package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.pythoncode.BeToPython
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression

/** The steps that write the shared tree as source: a program as one Java or Python module, one statement or value as
  * Java or Python, and a program as Python as execution runs it. Projects are laid out by
  * [[it.evadid.vm.conversion.writing.ProjectLayout]] (a Snap document is written by [[snapcode.SnapWriter.document]]).
  */
private[conversion] object WritingSteps {
  /** A program as one module of `language` (Java or Python), names spelled in `humanLanguage`: the language's writer
    * ([[LanguageWriter.written]], its patterns first) and its parts as one module ([[LanguageWriter.whole]]): Java's
    * classes (global code as `Main`), Python's module code with its classes where the writer places them; the empty
    * program in Python as its called entry function. Another language fails: it has no text module.
    */
  def module(language: ProgrammingLanguage, humanLanguage: HumanLanguage = English): SyncPipeline[ProgrammingStateBeExpression, String] =
    LanguageProfile.of(language).flatMap(_.writer).filter(_ => Pipelines.textLanguages.contains(language)) match {
      case Some(writer) => writer.written(humanLanguage).map(writer.whole(_) match {
        case "" if language == AppLanguage.Python => emptyPythonModule
        case text => text
      })
      case None => Pipeline.syncFromFunction(PipelineStepInfo("text-module", PipelineLayer.Writing))(_ =>
        StepResult.Failed(Diagnostic.failure(DiagnosticKind.Notice, Messages("NoTextModule", Messages.code(language.toString)))))
    }

  /** A program as the state of one text module of `language` ([[module]]), as [[ProgrammingStateTextBased.of]] writes:
    * the text languages' state writing ([[LanguageProfile.stateWriting]]).
    */
  def textState(language: ProgrammingLanguage): SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] = {
    val written = module(language)
    new SyncPipeline[ProgrammingStateBeExpression, ProgrammingState] {
      override val steps: Vector[PipelineStepInfo] = written.steps

      override def apply(program: ProgrammingStateBeExpression): PipelineResult[ProgrammingState] =
        written(program).map(text => ProgrammingStateTextBased.single(language, text, program.availableDependencies))
    }
  }

  /** The empty program written as a Python module: an explicit entry function, called at the end. */
  private lazy val emptyPythonModule: String = pythoncode.PythonWriter
    .written(English)(ProgrammingStateBeExpression.of(BeProgram.empty.fullProgram)).orThrow.globalCode.fold("")(_.text).trim

  /** One statement or value as `language` writes it ([[SourceSyntax.fragment]]), names spelled in `humanLanguage`; none
    * for a language without source ([[LanguageProfile.syntax]]).
    */
  def fragment(language: ProgrammingLanguage, humanLanguage: HumanLanguage): Option[SyncPipeline[BeExpression, String]] =
    LanguageProfile.of(language).flatMap(_.syntax).map(syntax => step(s"be-to-${PipelineSteps.languagePrefix(language)}-fragment",
      PipelineLayer.Writing, Some(Messages("Step-fragment", Messages.code(language.name))))(syntax.fragment(_, humanLanguage)))

  /** A program as one Python module as execution runs it, startup as it is ([[BeToPython.script]]), its turtle calls
    * going to the recording stubs ([[ExecutionRecording]]).
    */
  val pythonForExecution: SyncPipeline[BeExpression, String] =
    step("be-to-python-script", PipelineLayer.Writing)(BeToPython.script(_, English, Some(ExecutionRecording.module)))
}
