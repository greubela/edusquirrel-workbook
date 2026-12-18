package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage

/** The workbook's programming language: the one `chosen` in its navigation among the languages it `offers`. Eva's
  * other languages (such as its block language) are views of the answer that the workbook does not choose.
  */
final case class WorkbookLanguage(chosen: Var[ProgrammingLanguage], offered: StrictSignal[Seq[ProgrammingLanguage]]) {

  def offers(language: ProgrammingLanguage): Boolean = offered.now().contains(language)

  /** Makes `language` the workbook's where the workbook offers it; any other leaves the choice as it is. */
  def choose(language: ProgrammingLanguage): Unit = if offers(language) then chosen.set(language)
}
