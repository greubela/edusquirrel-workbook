package it.evadid.homepage.webElements.editor.code.component.javaeditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the Java component editor: the shared [[component]] labels and those of [[JavaStructureDialog]]. */
final class JavaEditorLabels(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]) {

  import JavaEditorLabels.Key

  val component: CodeComponentLabels = CodeComponentLabels(text, messages, CodeComponentLabels.LanguageLabels(
    InteractionEditorLabel.JavaEditor("Navigation"), InteractionEditorLabel.JavaEditor("Modes")))

  def apply(key: Key): Signal[String] = text(key.entry)

  /** Every label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)
}

object JavaEditorLabels {
  /** The dialogs' labels; each holds its label id. */
  enum Key(val entry: LanguageMapContentId) {
    case Delete extends Key(InteractionEditorLabel.JavaEditor("Delete"))
    case AddAttribute extends Key(InteractionEditorLabel.JavaEditor("AddAttribute"))
    case EditAttribute extends Key(InteractionEditorLabel.JavaEditor("EditAttribute"))
    case AttributeName extends Key(InteractionEditorLabel.JavaEditor("AttributeName"))
    case AttributeType extends Key(InteractionEditorLabel.JavaEditor("AttributeType"))
    case Initializer extends Key(InteractionEditorLabel.JavaEditor("Initializer"))
    case Visibility extends Key(InteractionEditorLabel.JavaEditor("Visibility"))
    case AddConstructor extends Key(InteractionEditorLabel.JavaEditor("AddConstructor"))
    case AssignFields extends Key(InteractionEditorLabel.JavaEditor("AssignFields"))
    case FieldExists extends Key(InteractionEditorLabel.JavaEditor("FieldExists"))
    case InvalidField extends Key(InteractionEditorLabel.JavaEditor("InvalidField"))
    case AddClass extends Key(InteractionEditorLabel.JavaEditor("AddClass"))
    case AddFunction extends Key(InteractionEditorLabel.JavaEditor("AddFunction"))
    case ClassName extends Key(InteractionEditorLabel.JavaEditor("ClassName"))
    case FunctionName extends Key(InteractionEditorLabel.JavaEditor("FunctionName"))
    case ReturnType extends Key(InteractionEditorLabel.JavaEditor("ReturnType"))
    case Parameters extends Key(InteractionEditorLabel.JavaEditor("Parameters"))
    case StaticMethod extends Key(InteractionEditorLabel.JavaEditor("StaticMethod"))
    case Cancel extends Key(InteractionEditorLabel.Editor("Cancel"))
    case InvalidClassName extends Key(InteractionEditorLabel.JavaEditor("InvalidClassName"))
    case ClassExists extends Key(InteractionEditorLabel.JavaEditor("ClassExists"))
    case ClassNotAdded extends Key(InteractionEditorLabel.JavaEditor("ClassNotAdded"))
    case InvalidFunctionName extends Key(InteractionEditorLabel.JavaEditor("InvalidFunctionName"))
    case MissingReturnType extends Key(InteractionEditorLabel.JavaEditor("MissingReturnType"))
    case FunctionNotAdded extends Key(InteractionEditorLabel.JavaEditor("FunctionNotAdded"))
  }
}
