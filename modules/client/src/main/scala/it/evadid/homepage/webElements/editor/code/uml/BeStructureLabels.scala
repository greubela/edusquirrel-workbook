package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[BeStructure]]'s dialogs and its class diagram (`ClassDiagram` map keys), and the diagram's own. */
final class BeStructureLabels(text: LanguageMapContentId => Signal[String]) {
  private def label(key: String) = text(InteractionEditorLabel.ClassDiagram(key))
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
  val deleteFunction: Signal[String] = label("DeleteFunction")
  val visibility: Signal[String] = label("Visibility")
  def visibilityOf(level: BeVisibility): Signal[String] = level match {
    case BeVisibility.Public => label("VisibilityPublic")
    case BeVisibility.Protected => label("VisibilityProtected")
    case BeVisibility.Package => label("VisibilityPackage")
    case BeVisibility.Private => label("VisibilityPrivate")
  }
}
