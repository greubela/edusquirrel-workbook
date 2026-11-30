package it.evadid.homepage.webElements.editor.code.uml.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.uml.UmlDiagramLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the block editor's class diagram and its dialogs (`BlockEditor` map keys), and the diagram's own. */
final class BlockStructureLabels(text: LanguageMapContentId => Signal[String]) {
  private def label(key: String) = text(InteractionEditorLabel.BlockEditor(key))
  val diagram: UmlDiagramLabels = UmlDiagramLabels(text)
  val navigation: Signal[String] = label("Navigation")
  val diagramHint: Signal[String] = label("DiagramHint")
  val addClass: Signal[String] = label("AddClass")
  val addFunction: Signal[String] = label("AddFunction")
  val addMethod: Signal[String] = label("AddMethod")
  val addAttribute: Signal[String] = label("AddAttribute")
  val name: Signal[String] = label("Name")
  val dataType: Signal[String] = label("Type")
  val parameters: Signal[String] = label("Parameters")
  val addParameter: Signal[String] = label("AddParameter")
  val removeParameter: Signal[String] = label("RemoveParameter")
  val result: Signal[String] = label("Result")
  val noResult: Signal[String] = label("NoResult")
  val create: Signal[String] = label("Create")
  val nameInvalid: Signal[String] = label("NameInvalid")
  val nameTaken: Signal[String] = label("NameTaken")
}
