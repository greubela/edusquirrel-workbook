package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.state.ProgrammingState

/** Why a language switch failed: the typed cause and the converter's `message`, the message resolved in the page language. */
final case class EvaConversionFailure(error: ProgrammingConversionError, message: MessageText)

object EvaConversionFailure {
  def of(result: PipelineResult[ProgrammingState]): Option[EvaConversionFailure] =
    result.failure.map(failure =>
      EvaConversionFailure(failure.conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct)), failure.message))
}
