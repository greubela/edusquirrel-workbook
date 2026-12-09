package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** Why a language switch failed: the typed cause and the converter's `message`, each shown in the page language. */
final case class EvaConversionFailure(error: ProgrammingConversionError, message: LanguageMap[HumanLanguage])

object EvaConversionFailure {
  def of(result: PipelineResult[ProgrammingState]): Option[EvaConversionFailure] =
    result.failure.map(failure =>
      EvaConversionFailure(failure.conversion.getOrElse(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct)), failure.message))
}
