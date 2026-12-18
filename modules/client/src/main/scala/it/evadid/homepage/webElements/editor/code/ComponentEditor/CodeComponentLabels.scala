package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.SourceWarningLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[CodeComponentEditor]]: the shared [[Key]]s, core's texts in words (`messages`) and the labels naming
  * the language (`languageLabels`).
  */
final class CodeComponentLabels(text: LanguageMapContentId => Signal[String], val messages: Signal[MessageText => String],
    languageLabels: CodeComponentLabels.LanguageLabels) {

  import CodeComponentLabels.Key

  val warnings: SourceWarningLabels = SourceWarningLabels(text, messages)
  val uml: UmlStructureSelector.OriginLabels = UmlStructureSelector.OriginLabels(text)

  def apply(key: Key): Signal[String] = text(key.entry)

  /** The diagram's accessible name, e.g. "Java classes and members". */
  def navigation: Signal[String] = text(languageLabels.navigation)

  /** The mode tabs' accessible name. */
  def modes: Signal[String] = text(languageLabels.modes)

  /** The heading of UML Mode's class diagram. */
  def diagramHeading: Signal[String] = text(InteractionEditorLabel.ClassDiagram("Title"))

  /** Every shared label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)

  /** The label `key` selects for each value of `value`. */
  def select[A](value: Signal[A])(key: A => Key): Signal[String] = value.combineWith(all).map((current, texts) => texts(key(current)))
}

object CodeComponentLabels {
  /** Labels whose text names the language. */
  final case class LanguageLabels(navigation: LanguageMapContentId, modes: LanguageMapContentId)

  /** The labels all languages share; each holds its label id. */
  enum Key(val entry: LanguageMapContentId) {
    case ClassDiagramHint extends Key(InteractionEditorLabel.ClassDiagram("Hint"))
    case TaskReference extends Key(InteractionEditorLabel.CodeComponentEditor("TaskReference"))
    case PrivateMembers extends Key(InteractionEditorLabel.ClassDiagram("PrivateMembers"))
    case StructureButtons extends Key(InteractionEditorLabel.ClassDiagram("StructureButtons"))
    case Shown extends Key(InteractionEditorLabel.EvaEditor("Shown"))
    case Hidden extends Key(InteractionEditorLabel.EvaEditor("Hidden"))
    case FlowchartGutter extends Key(InteractionEditorLabel.CodeComponentEditor("FlowchartGutter"))
    case SilentWarnings extends Key(InteractionEditorLabel.CodeComponentEditor("SilentWarnings"))
    case NoClasses extends Key(InteractionEditorLabel.CodeComponentEditor("NoClasses"))
    case NoClassesHint extends Key(InteractionEditorLabel.CodeComponentEditor("NoClassesHint"))
    case ModeClass extends Key(InteractionEditorLabel.CodeComponentEditor("ModeClass"))
    case ModeFunction extends Key(InteractionEditorLabel.CodeComponentEditor("ModeFunction"))
    case ModeUml extends Key(InteractionEditorLabel.CodeComponentEditor("ModeUml"))
    case ViewFunction extends Key(InteractionEditorLabel.CodeComponentEditor("ViewFunction"))
    case ViewClass extends Key(InteractionEditorLabel.CodeComponentEditor("ViewClass"))
    case ViewUml extends Key(InteractionEditorLabel.CodeComponentEditor("ViewUml"))
    case ViewEmpty extends Key(InteractionEditorLabel.CodeComponentEditor("ViewEmpty"))
    /** Why Class Mode shows a class where Function Mode was chosen: drafts or unreadable code outside the function. */
    case FunctionViewRefused extends Key(InteractionEditorLabel.CodeComponentEditor("FunctionViewRefused"))
    case SelectionHeading extends Key(InteractionEditorLabel.CodeComponentEditor("SelectionHeading"))
    case ChooseEntry extends Key(InteractionEditorLabel.CodeComponentEditor("ChooseEntry"))
    case ChooseEntryHint extends Key(InteractionEditorLabel.CodeComponentEditor("ChooseEntryHint"))
    case DraftWarning extends Key(InteractionEditorLabel.CodeComponentEditor("DraftWarning"))
    case Unreadable extends Key(InteractionEditorLabel.CodeComponentEditor("Unreadable"))
    case Transformation extends Key(InteractionEditorLabel.CodeComponentEditor("Transformation"))
    case Intrinsics extends Key(InteractionEditorLabel.CodeComponentEditor("Intrinsics"))
    case Commit extends Key(InteractionEditorLabel.CodeComponentEditor("Commit"))
    case CommitHint extends Key(InteractionEditorLabel.CodeComponentEditor("CommitHint"))
    case Committed extends Key(InteractionEditorLabel.CodeComponentEditor("Committed"))
    case CommitAnalysing extends Key(InteractionEditorLabel.CodeComponentEditor("CommitAnalysing"))
    case CommitSwitchesView extends Key(InteractionEditorLabel.CodeComponentEditor("CommitSwitchesView"))
    case CommitSwitchesViewHint extends Key(InteractionEditorLabel.CodeComponentEditor("CommitSwitchesViewHint"))
    case Normalize extends Key(InteractionEditorLabel.CodeComponentEditor("Normalize"))
    case NormalizeHint extends Key(InteractionEditorLabel.CodeComponentEditor("NormalizeHint"))
    case ModuleClash extends Key(InteractionEditorLabel.CodeComponentEditor("ModuleClash"))
  }
}
