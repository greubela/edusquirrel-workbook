package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Python component editor: the shared [[component]] labels and, by `PythonEditor` key, those of
  * [[PythonStructureDialog]].
  */
final class PythonEditorLabels(text: LanguageMapContentId => Signal[String]) {
  def apply(key: String): Signal[String] = text(InteractionEditorLabel.PythonEditor(key))
  def apply(id: LanguageMapContentId): Signal[String] = text(id)

  val component: CodeComponentLabels = CodeComponentLabels(text, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.PythonEditor("Navigation"), InteractionEditorLabel.PythonEditor("Modes"), InteractionEditorLabel.PythonEditor("SourceHeading")))
}
