package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.javacode.BeToJava
import it.evadid.vm.conversion.pythoncode.BeToPython

/** The steps that write parts of the shared tree as source: one statement or value as Java or Python, and a program as
  * Python as execution runs it. Whole programs are written by their [[it.evadid.vm.conversion.writing.LanguageWriter]]
  * (a Snap document by [[snapcode.SnapWriter.document]]).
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
}
