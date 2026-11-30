package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Java component editor: the shared [[component]] labels with those naming Java. */
final class JavaEditorLabels(text: LanguageMapContentId => Signal[String]) {
  val component: CodeComponentLabels = CodeComponentLabels(text, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.JavaEditor("Navigation"), InteractionEditorLabel.JavaEditor("Modes"), InteractionEditorLabel.JavaEditor("SourceHeading")))
}

object JavaEditorLabels {
  def fromContent(text: LanguageMapContentId => Signal[String]): JavaEditorLabels = JavaEditorLabels(text)
}
