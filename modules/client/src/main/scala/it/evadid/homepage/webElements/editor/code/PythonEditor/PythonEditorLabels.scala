package it.evadid.homepage.webElements.editor.code.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.EvaEditor.uml.UmlStructureSelector
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[PythonComponentEditor]]: its own `PythonEditor` labels and the shared class-diagram ones. */
final class PythonEditorLabels(text: LanguageMapContentId => Signal[String]) {
  def apply(key: String): Signal[String] = text(InteractionEditorLabel.PythonEditor(key))
  def apply(id: LanguageMapContentId): Signal[String] = text(id)
  val classDiagram: UmlStructureSelector.OriginLabels = UmlStructureSelector.OriginLabels(text)
}
