package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.diagnostics.UnsupportedReason
import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{Origin, Phase}
import it.evadid.vm.conversion.layer.ProgramParser

/** Module 2: reads Python modules ([[PythonGrammar]] over the normalized text, [[PythonSourceText]]); spans refer to
  * the text as written. A text the grammar cannot read as a whole is one unparsable statement.
  */
private[conversion] object PythonProgramParser extends ProgramParser[PythonModule[Phase.Parsed]] {
  override val language: ProgrammingLanguage = AppLanguage.Python

  override protected val moduleStepInfo: PipelineStepInfo =
    PipelineStepInfo("python-parse-module", PipelineLayer.Parsed)

  override def parseModule(module: ModuleId, text: String): PythonModule[Phase.Parsed] = {
    val whole = Origin.Source(module, SourceLines(text).span(0, text.length))
    val input = PythonSourceText(text)
    fastparse.parse(input.text, context => PythonGrammar(text, input, module).module(using context)) match {
      case Parsed.Success(statements, _) => PythonModule(whole, statements)
      case failure: Parsed.Failure =>
        PythonModule(whole, Vector(PythonUnparsable(whole, UnsupportedReason.ParserFailure(failure.trace().longAggregateMsg))))
    }
  }
}
