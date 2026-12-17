package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.vectorShapes.blocks.{BlockKeywords, BlockLook, ControlFlowDisplay}
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockCategory
import it.evadid.vm.editing.tree.BeValueInput.Kind

/** UI strings of the block editor and the header texts of its blocks; supply them with [[fromContent]] from a workbook renderer. */
final case class BlockEditorLabels(
    tab: Signal[String],
    library: Signal[String],
    libraryHint: Signal[String],
    program: Signal[String],
    mainProgram: Signal[String],
    placeholders: Signal[String],
    controlFlow: Signal[String],
    controlFlowOption: ControlFlowDisplay => Signal[String],
    look: Signal[String],
    lookOption: BlockLook => Signal[String],
    categories: Signal[String],
    category: BlockCategory => Signal[String],
    editValue: Signal[String],
    apply: Signal[String],
    cancel: Signal[String],
    invalid: Kind => Signal[String],
    newVariable: Signal[String],
    setVariable: Signal[String],
    variable: Signal[String],
    noVariables: Signal[String],
    name: Signal[String],
    dataType: Signal[String],
    create: Signal[String],
    nameInvalid: Signal[String],
    nameTaken: Signal[String],
    keywords: Signal[BlockKeywords]
)

object BlockEditorLabels {
  def fromContent(text: LanguageMapContentId => Signal[String]): BlockEditorLabels = {
    BlockEditorLabels(
      tab = text(InteractionEditorLabel.BlockEditor("Tab")),
      library = text(InteractionEditorLabel.BlockEditor("Library")),
      libraryHint = text(InteractionEditorLabel.BlockEditor("LibraryHint")),
      program = text(InteractionEditorLabel.BlockEditor("Program")),
      mainProgram = text(InteractionEditorLabel.BlockEditor("MainProgram")),
      placeholders = text(InteractionEditorLabel.BlockEditor("Placeholders")),
      controlFlow = text(InteractionEditorLabel.BlockEditor("ControlFlow")),
      controlFlowOption = {
        case ControlFlowDisplay.Hidden => text(InteractionEditorLabel.BlockEditor("FlowHidden"))
        case ControlFlowDisplay.Backgrounds => text(InteractionEditorLabel.BlockEditor("FlowBackgrounds"))
        case ControlFlowDisplay.Full => text(InteractionEditorLabel.BlockEditor("FlowFull"))
      },
      look = text(InteractionEditorLabel.BlockEditor("Look")),
      lookOption = {
        case BlockLook.Eva => text(InteractionEditorLabel.BlockEditor("LookEva"))
        case BlockLook.Snap => text(InteractionEditorLabel.BlockEditor("LookSnap"))
      },
      categories = text(InteractionEditorLabel.BlockEditor("Categories")),
      // A custom category is named in its project.
      category = {
        case BlockCategory.Custom(name) => Val(name)
        case BlockCategory.Motion => text(InteractionEditorLabel.BlockEditor("CategoryMotion"))
        case BlockCategory.Looks => text(InteractionEditorLabel.BlockEditor("CategoryLooks"))
        case BlockCategory.Sound => text(InteractionEditorLabel.BlockEditor("CategorySound"))
        case BlockCategory.Pen => text(InteractionEditorLabel.BlockEditor("CategoryPen"))
        case BlockCategory.Control => text(InteractionEditorLabel.BlockEditor("CategoryControl"))
        case BlockCategory.Sensing => text(InteractionEditorLabel.BlockEditor("CategorySensing"))
        case BlockCategory.Operators => text(InteractionEditorLabel.BlockEditor("CategoryOperators"))
        case BlockCategory.Variables => text(InteractionEditorLabel.BlockEditor("CategoryVariables"))
        case BlockCategory.Lists => text(InteractionEditorLabel.BlockEditor("CategoryLists"))
        case BlockCategory.Other => text(InteractionEditorLabel.BlockEditor("CategoryOther"))
        case BlockCategory.Embroidery => text(InteractionEditorLabel.BlockEditor("CategoryEmbroidery"))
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
      newVariable = text(InteractionEditorLabel.BlockEditor("NewVariable")),
      setVariable = text(InteractionEditorLabel.BlockEditor("SetVariable")),
      variable = text(InteractionEditorLabel.BlockEditor("Variable")),
      noVariables = text(InteractionEditorLabel.BlockEditor("NoVariables")),
      name = text(InteractionEditorLabel.BlockEditor("Name")),
      dataType = text(InteractionEditorLabel.BlockEditor("Type")),
      create = text(InteractionEditorLabel.BlockEditor("Create")),
      nameInvalid = text(InteractionEditorLabel.BlockEditor("NameInvalid")),
      nameTaken = text(InteractionEditorLabel.BlockEditor("NameTaken")),
      keywords = Signal.combineSeq(BlockKeywords.Keyword.values.toSeq.map(keyword => text(keyword.id).map(keyword -> _)))
        .map(templates => BlockKeywords(templates.toMap))
    )
  }
}
