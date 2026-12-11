package it.evadid.vm.conversion.pythoncode

import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.conversion.layer.{Origin, Phase}
import it.evadid.vm.conversion.layer.ProgramParser

/** Module 2: reads Python modules ([[PythonGrammar]] over the normalized text, [[PythonSourceText]]); spans refer to
  * the text as written. A text the grammar cannot read as a whole is one unparsable statement.
  */
private[conversion] object PythonProgramParser extends ProgramParser[PythonModule[Phase.Parsed]] {
  /** The reason of lines the grammar cannot read, unless a common mistake explains them. */
  val unreadableLine = "Python source cannot be read"

  override val language: ProgrammingLanguage = AppLanguage.Python

  override protected val moduleStepInfo: PipelineStepInfo =
    PipelineStepInfo("python-parse-module", PipelineLayer.Parsed, "Read a Python module", "Python-Modul lesen")

  /** The hint `text` spells as declarations write it (`list[Server]`), read by the grammar's hint rule. */
  def hintOf(text: String): PythonTypeHint =
    PythonGrammar(text, PythonSourceText(text), ModuleId.forKind(SourceKind.PythonModule)).hintOnly

  override def parseModule(module: ModuleId, text: String): PythonModule[Phase.Parsed] = {
    val whole = Origin.Source(module, SourceLines(text).span(0, text.length))
    val input = PythonSourceText(text)
    fastparse.parse(input.text, context => PythonGrammar(text, input, module).module(using context)) match {
      case Parsed.Success(statements, _) => PythonModule(whole, statements)
      case failure: Parsed.Failure =>
        PythonModule(whole, Vector(PythonUnparsable(whole, s"Python Parsing Error: ${failure.trace().longAggregateMsg}")))
    }
  }
}
