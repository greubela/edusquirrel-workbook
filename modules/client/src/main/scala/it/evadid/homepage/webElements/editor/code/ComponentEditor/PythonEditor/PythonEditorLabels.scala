package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Python component editor: the shared [[component]] labels and, by id, those of
  * [[PythonStructureDialog]].
  */
final class PythonEditorLabels(text: LanguageMapContentId => Signal[String]) {
  def apply(id: LanguageMapContentId): Signal[String] = text(id)

  val component: CodeComponentLabels = CodeComponentLabels(text, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.PythonEditor("Navigation"), InteractionEditorLabel.PythonEditor("Modes")))
}
