package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.javacode.BeToJava
import it.evadid.vm.conversion.pythoncode.BeToPython
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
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
    LanguageWriter.forLanguage(language).filter(_ => Pipelines.textLanguages.contains(language)) match {
      case Some(writer) => writer.written(humanLanguage).map(writer.whole(_) match {
        case "" if language == AppLanguage.Python => emptyPythonModule
        case text => text
      })
      case None => Pipeline.syncFromFunction(PipelineStepInfo("text-module", PipelineLayer.Writing, "Write a text module", "Ein Textmodul schreiben", "Écrire un module texte"))(_ =>
        StepResult.Failed(PipelineDiagnostic(PipelineMessage(s"$language has no text module.", s"$language hat kein Textmodul.", s"$language n’a pas de module texte."))))
    }

  /** The empty program written as a Python module: an explicit entry function, called at the end. */
  private lazy val emptyPythonModule: String = LanguageWriter.forLanguage(AppLanguage.Python).get
    .written(English)(ProgrammingStateBeExpression.of(BeProgram.empty.fullProgram)).orThrow.globalCode.fold("")(_.text).trim

  /** One statement or value as Java ([[BeToJava.fragment]]). */
  def javaFragment(humanLanguage: HumanLanguage): SyncPipeline[BeExpression, String] =
    step("be-to-java-fragment", PipelineLayer.Writing, "Write Java", "Java schreiben", "Écrire en Java")(BeToJava.fragment(_, humanLanguage))

  /** A program as one Python module as execution runs it, startup as it is ([[BeToPython.script]]). */
  val pythonForExecution: SyncPipeline[BeExpression, String] =
    step("be-to-python-script", PipelineLayer.Writing, "Write Python to run", "Python zum Ausführen schreiben", "Écrire en Python pour l’exécution")(BeToPython.script(_, English))

  /** One statement or value as Python ([[BeToPython.fragment]]); `withoutUnparsable` leaves unparsable source out. */
  def pythonFragment(humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): SyncPipeline[BeExpression, String] =
    step("be-to-python-fragment", PipelineLayer.Writing, "Write Python", "Python schreiben", "Écrire en Python")(BeToPython.fragment(_, humanLanguage, withoutUnparsable))
}
