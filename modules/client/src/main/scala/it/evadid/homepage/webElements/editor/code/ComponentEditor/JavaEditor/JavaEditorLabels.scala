package it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.ComponentEditor.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Java component editor: the shared [[component]] labels and those of [[JavaStructureDialog]]. */
final class JavaEditorLabels(text: LanguageMapContentId => Signal[String]) {
  import JavaEditorLabels.Key
  val component: CodeComponentLabels = CodeComponentLabels(text, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.JavaEditor("Navigation"), InteractionEditorLabel.JavaEditor("Modes"), InteractionEditorLabel.JavaEditor("SourceHeading")))

  def apply(key: Key): Signal[String] = text(key.entry)

  /** Every label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)
}

object JavaEditorLabels {
  /** The dialogs' labels; each name is its key in the `JavaEditor` or shared `Editor` labels. */
  enum Key {
    case Delete, AddAttribute, EditAttribute, AttributeName, AttributeType, Initializer, Visibility, AddConstructor, AssignFields, FieldExists
    case AddClass, AddFunction
    case ClassName, FunctionName, ReturnType, Parameters, StaticMethod, Cancel
    case InvalidClassName, ClassExists, ClassNotAdded
    case InvalidFunctionName, MissingReturnType, FunctionNotAdded

    def entry: LanguageMapContentId = this match {
      case Cancel => InteractionEditorLabel.Editor("Cancel")
      case _ => InteractionEditorLabel.JavaEditor(toString)
    }
  }

  def fromContent(text: LanguageMapContentId => Signal[String]): JavaEditorLabels = JavaEditorLabels(text)
}
