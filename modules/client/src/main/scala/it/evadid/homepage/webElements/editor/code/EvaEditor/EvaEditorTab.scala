package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.vm.conversion.ConversionResult
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** A language choice of Eva's [[it.evadid.homepage.webElements.basic.HtmlTabbedElement]], not a retained editor:
  * its content, the language editor, is created only while the answer is in this language.
  */
trait EvaEditorTab extends ProgrammingLanguageTab[EvaEditorTab.Binding] {
  def css: String = ""
  def convert(source: ProgrammingState, environment: ProgrammingEnvironment): ConversionResult =
    source.inEnvironment(environment).convertToLanguage(language)
}

object EvaEditorTab {
  /** What Eva supplies to the selected tab's editor: the central answer, the views of Eva's configuration Var that
    * configure the structure editors and the Snap editor, and the editor context.
    */
  final case class Binding(answer: Var[ProgrammingState], fractionalConfig: Var[FractionalCodeEditorConfig],
      snapConfig: Var[SnapCodeEditorConfig], context: EvaEditorContext)
}
