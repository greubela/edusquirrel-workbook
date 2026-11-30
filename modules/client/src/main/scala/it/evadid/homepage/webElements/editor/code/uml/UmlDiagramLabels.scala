package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.uml.UmlClassOrigin
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** The class diagram's own labels (`ClassDiagram` map keys): stereotypes and hints of read-only boxes, the hint of
  * implied members, collapsing, and renaming and deleting classes.
  */
final class UmlDiagramLabels(text: LanguageMapContentId => Signal[String]) {
  /** The stereotype shown above a read-only class's name, and the hint explaining it. */
  def of(origin: UmlClassOrigin): Option[(Signal[String], Signal[String])] = origin match {
    case UmlClassOrigin.Program => None
    case UmlClassOrigin.Library => Some(label("LibraryClass") -> label("LibraryClassHint"))
    case UmlClassOrigin.Unknown => Some(label("UnknownClass") -> label("UnknownClassHint"))
  }
  def impliedHint: Signal[String] = label("ImpliedMemberHint")
  def expandClass: Signal[String] = label("ExpandClass")
  def collapseClass: Signal[String] = label("CollapseClass")
  def renameClass: Signal[String] = label("RenameClass")
  def deleteClass: Signal[String] = label("DeleteClass")
  def newName: Signal[String] = label("NewName")
  /** Asks whether to delete; `{name}` is the class. */
  def deleteQuestion: Signal[String] = label("DeleteQuestion")
  def classNotChanged: Signal[String] = label("ClassNotChanged")
  /** Says that the diagram shows the last readable version of the program. */
  def staleDiagram: Signal[String] = label("StaleDiagram")
  def cancel: Signal[String] = text(InteractionEditorLabel.Editor("Cancel"))
  private def label(key: String) = text(InteractionEditorLabel.ClassDiagram(key))
}
