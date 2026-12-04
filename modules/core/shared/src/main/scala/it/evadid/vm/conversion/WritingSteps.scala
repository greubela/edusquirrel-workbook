package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.javacode.BeToJava
import it.evadid.vm.conversion.pythoncode.BeToPython
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** The steps that write the shared tree as source: a whole program's Snap document, one statement or value as Java or
  * Python, and a program as Python as execution runs it. Whole text programs are written by their
  * [[it.evadid.vm.conversion.writing.LanguageWriter]].
  */
private[conversion] object WritingSteps {
  /** One statement or value as Java ([[BeToJava.fragment]]). */
  def javaFragment(humanLanguage: HumanLanguage): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-java-fragment", PipelineLayer.Writing, "Write Java", "Java schreiben")(BeToJava.fragment(_, humanLanguage))

  /** A program as one Python module as execution runs it, startup as it is ([[BeToPython.script]]). */
  val pythonForExecution: SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-script", PipelineLayer.Writing, "Write Python to run", "Python zum Ausführen schreiben")(BeToPython.script(_, it.evadid.core.datastructures.language.AppLanguage.English))

  /** One statement or value as Python ([[BeToPython.fragment]]); `withoutUnparsable` leaves unparsable source out. */
  def pythonFragment(humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-fragment", PipelineLayer.Writing, "Write Python", "Python schreiben")(BeToPython.fragment(_, humanLanguage, withoutUnparsable))

  /** The program as a Snap document with its meta information, names spelled in `humanLanguage` ([[BeToSnap.document]]). */
  def snapWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    step("be-to-snap", PipelineLayer.Writing, "Write Snap", "Snap schreiben")(BeToSnap.document(_, humanLanguage))
}
