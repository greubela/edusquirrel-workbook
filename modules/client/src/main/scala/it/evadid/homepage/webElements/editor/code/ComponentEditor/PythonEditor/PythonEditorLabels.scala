package it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Python component editor: the shared [[component]] labels with those naming Python. */
final class PythonEditorLabels(text: LanguageMapContentId => Signal[String]) {
  val component: CodeComponentLabels = CodeComponentLabels(text, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.PythonEditor("Navigation"), InteractionEditorLabel.PythonEditor("Modes"), InteractionEditorLabel.PythonEditor("SourceHeading")))
}
