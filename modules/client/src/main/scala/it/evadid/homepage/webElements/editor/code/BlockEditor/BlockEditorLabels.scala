package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.vectorShapes.blocks.ControlFlowDisplay
import it.evadid.vm.editing.BeValueInput.Kind
import it.evadid.homepage.webElements.editor.code.ComponentEditor.UmlStructureSelector

/** UI strings of the block editor; supply them with [[fromContent]] from a workbook renderer. */
final case class BlockEditorLabels(
    tab: Signal[String],
    library: Signal[String],
    libraryHint: Signal[String],
    program: Signal[String],
    placeholders: Signal[String],
    controlFlow: Signal[String],
    controlFlowOption: ControlFlowDisplay => Signal[String],
    editValue: Signal[String],
    apply: Signal[String],
    cancel: Signal[String],
    invalid: Kind => Signal[String],
    structure: BlockEditorLabels.Structure
)

object BlockEditorLabels {
  /** The class diagram, its adding forms and the variable blocks and dialogs. */
  final class Structure(text: LanguageMapContentId => Signal[String]) {
    private def label(key: String) = text(InteractionEditorLabel.BlockEditor(key))
    val uml: UmlStructureSelector.OriginLabels = UmlStructureSelector.OriginLabels(text)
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
    val newVariable: Signal[String] = label("NewVariable")
    val setVariable: Signal[String] = label("SetVariable")
    val variable: Signal[String] = label("Variable")
    val noVariables: Signal[String] = label("NoVariables")
  }

  def fromContent(text: LanguageMapContentId => Signal[String]): BlockEditorLabels = {
    BlockEditorLabels(
      tab = text(InteractionEditorLabel.BlockEditor("Tab")),
      library = text(InteractionEditorLabel.BlockEditor("Library")),
      libraryHint = text(InteractionEditorLabel.BlockEditor("LibraryHint")),
      program = text(InteractionEditorLabel.BlockEditor("Program")),
      placeholders = text(InteractionEditorLabel.BlockEditor("Placeholders")),
      controlFlow = text(InteractionEditorLabel.BlockEditor("ControlFlow")),
      controlFlowOption = {
        case ControlFlowDisplay.Hidden => text(InteractionEditorLabel.BlockEditor("FlowHidden"))
        case ControlFlowDisplay.Backgrounds => text(InteractionEditorLabel.BlockEditor("FlowBackgrounds"))
        case ControlFlowDisplay.Full => text(InteractionEditorLabel.BlockEditor("FlowFull"))
      },
      editValue = text(InteractionEditorLabel.BlockEditor("EditValue")),
      apply = text(InteractionEditorLabel.BlockEditor("Apply")),
      cancel = text(InteractionEditorLabel.Editor("Cancel")),
      invalid = {
        case Kind.Number => text(InteractionEditorLabel.BlockEditor("InvalidNumber"))
        case Kind.Integer => text(InteractionEditorLabel.BlockEditor("InvalidInteger"))
        case Kind.Boolean => text(InteractionEditorLabel.BlockEditor("InvalidBoolean"))
        case Kind.Text => text(InteractionEditorLabel.BlockEditor("InvalidText"))
        case Kind.Date => text(InteractionEditorLabel.BlockEditor("InvalidDate"))
        case Kind.AnyValue => text(InteractionEditorLabel.BlockEditor("InvalidAnyValue"))
      },
      structure = Structure(text)
    )
  }
}
