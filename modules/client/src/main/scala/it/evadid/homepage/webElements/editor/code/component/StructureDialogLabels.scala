package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of the [[StructureDialog]], the same in every language. */
final class StructureDialogLabels(text: LanguageMapContentId => Signal[String]) {

  import StructureDialogLabels.Key

  def apply(key: Key): Signal[String] = text(key.entry)

  /** Every label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)
}

object StructureDialogLabels {
  /** The labels; each holds its label id. */
  enum Key(val entry: LanguageMapContentId) {
    case AddClass extends Key(InteractionEditorLabel.StructureDialog("AddClass"))
    case AddFunction extends Key(InteractionEditorLabel.StructureDialog("AddFunction"))
    case AddAttribute extends Key(InteractionEditorLabel.StructureDialog("AddAttribute"))
    case EditAttribute extends Key(InteractionEditorLabel.StructureDialog("EditAttribute"))
    case AddConstructor extends Key(InteractionEditorLabel.StructureDialog("AddConstructor"))
    case Name extends Key(InteractionEditorLabel.StructureDialog("Name"))
    case Parameters extends Key(InteractionEditorLabel.StructureDialog("Parameters"))
    case Type extends Key(InteractionEditorLabel.StructureDialog("Type"))
    case ReturnType extends Key(InteractionEditorLabel.StructureDialog("ReturnType"))
    case Optional extends Key(InteractionEditorLabel.StructureDialog("Optional"))
    case Initializer extends Key(InteractionEditorLabel.StructureDialog("Initializer"))
    case Visibility extends Key(InteractionEditorLabel.StructureDialog("Visibility"))
    case StaticMethod extends Key(InteractionEditorLabel.StructureDialog("StaticMethod"))
    case StaticAttribute extends Key(InteractionEditorLabel.StructureDialog("StaticAttribute"))
    case AssignAttributes extends Key(InteractionEditorLabel.StructureDialog("AssignAttributes"))
    case ParametersAsAttributes extends Key(InteractionEditorLabel.StructureDialog("ParametersAsAttributes"))
    case Delete extends Key(InteractionEditorLabel.StructureDialog("Delete"))
    case Cancel extends Key(InteractionEditorLabel.Editor("Cancel"))
    case InvalidName extends Key(InteractionEditorLabel.StructureDialog("InvalidName"))
    case MissingType extends Key(InteractionEditorLabel.StructureDialog("MissingType"))
    case Exists extends Key(InteractionEditorLabel.StructureDialog("Exists"))
    case Unreadable extends Key(InteractionEditorLabel.StructureDialog("Unreadable"))
  }
}
