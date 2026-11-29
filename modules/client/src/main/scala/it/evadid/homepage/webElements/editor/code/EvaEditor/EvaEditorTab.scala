package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.homepage.webElements.basic.HtmlTabElement
import it.evadid.vm.conversion.ConversionResult
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** A language choice of Eva's [[it.evadid.homepage.webElements.basic.HtmlTabbedElement]], not a retained editor:
  * its content, the language editor, is created only while the answer is in this language.
  */
trait EvaEditorTab extends HtmlTabElement[EvaEditorTab.Binding] {
  def language: ProgrammingLanguage
  override def tabKey: String = language.name
  /** Language names stay untranslated; descriptive captions come from the context's labels. */
  override def caption(binding: EvaEditorTab.Binding): Signal[String] = Val(language.name)
  def css: String = ""
  def convert(source: ProgrammingState, environment: ProgrammingEnvironment): ConversionResult =
    source.inEnvironment(environment).convertToLanguage(language)
}

object EvaEditorTab {
  /** What Eva supplies to the selected tab's editor: the central answer and the editor context. */
  final case class Binding(answer: Var[ProgrammingState], context: EvaEditorContext)
}
