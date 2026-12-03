package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** Why a language switch failed: the typed cause, shown localized, and the parser's technical `detail`. */
final case class EvaConversionFailure(error: ProgrammingConversionError, detail: String)

object EvaConversionFailure {
  def of(result: PipelineResult[ProgrammingState]): Option[EvaConversionFailure] =
    result.failure.map(failure =>
      EvaConversionFailure(failure.conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct)), failure.text))
}
