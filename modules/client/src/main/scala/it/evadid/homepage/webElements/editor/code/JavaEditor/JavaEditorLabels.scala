package it.evadid.homepage.webElements.editor.code.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[JavaComponentEditor]]. */
final class JavaEditorLabels(text: LanguageMapContentId => Signal[String]) {
  import JavaEditorLabels.Key
  val warnings = it.evadid.homepage.webElements.editor.code.program.SourceWarningLabels(text)
  val uml = it.evadid.homepage.webElements.editor.code.EvaEditor.uml.UmlStructureSelector.OriginLabels(text)

  def apply(key: Key): Signal[String] = text(key.entry)

  /** Every label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)

  /** The label `key` selects for each value of `value`. */
  def select[A](value: Signal[A])(key: A => Key): Signal[String] = value.combineWith(all).map((current, texts) => texts(key(current)))
}

object JavaEditorLabels {
  /** The editor's labels; each name is its key in the `JavaEditor`, `ClassDiagram` or shared `Editor` labels. */
  enum Key {
    case ShowClasses, HideClasses, Navigation, ClassDiagram, ClassDiagramHint, TaskReference
    case Delete, AddAttribute, EditAttribute, AttributeName, AttributeType, Initializer, Visibility, AddConstructor, AssignFields, FieldExists
    case NoClasses, NoClassesHint, AddClass, AddFunction
    case Modes, ModeClass, ModeFunction, ModeFull
    case ViewFunction, ViewClass, ViewSource, ViewEmpty
    case SourceHeading, SelectionHeading, EditsKept, ChooseEntry, ChooseEntryHint, DraftWarning
    case ClassName, FunctionName, ReturnType, Parameters, StaticMethod, Cancel
    case InvalidClassName, ClassExists, ClassNotAdded
    case InvalidFunctionName, MissingReturnType, FunctionNotAdded

    def entry: LanguageMapContentId = this match {
      case ShowClasses | HideClasses => InteractionEditorLabel.ClassDiagram(toString)
      case ClassDiagram => InteractionEditorLabel.ClassDiagram("Title")
      case ClassDiagramHint => InteractionEditorLabel.ClassDiagram("Hint")
      case Cancel => InteractionEditorLabel.Editor("Cancel")
      case _ => InteractionEditorLabel.JavaEditor(toString)
    }
  }

  def fromContent(text: LanguageMapContentId => Signal[String]): JavaEditorLabels = JavaEditorLabels(text)
}
