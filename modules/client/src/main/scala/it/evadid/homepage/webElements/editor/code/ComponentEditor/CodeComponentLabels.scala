package it.evadid.homepage.webElements.editor.code.ComponentEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConversionTexts
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.SourceWarningLabels
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[CodeComponentEditor]]: the shared [[Key]]s and the labels naming the language (`languageLabels`). */
final class CodeComponentLabels(text: LanguageMapContentId => Signal[String], languageLabels: CodeComponentLabels.LanguageLabels) {
  import CodeComponentLabels.Key
  val warnings: SourceWarningLabels = SourceWarningLabels(text)
  val uml: UmlStructureSelector.OriginLabels = UmlStructureSelector.OriginLabels(text)
  /** Eva's conversion texts, whose list of what committing rewrites the commit button shows. */
  lazy val conversion: Signal[EvaConversionTexts] = EvaConversionTexts.fromContent(text)
  /** Eva's texts of reports of what converting changes, which the question before merging modules shows. */
  lazy val stateDialogs: Signal[it.evadid.homepage.webElements.editor.code.EvaEditor.EvaStateDialogTexts] =
    it.evadid.homepage.webElements.editor.code.EvaEditor.EvaStateDialogTexts.fromContent(text)

  def apply(key: Key): Signal[String] = text(key.entry)

  /** The diagram's accessible name, e.g. "Java classes and members". */
  def navigation: Signal[String] = text(languageLabels.navigation)
  /** The mode tabs' accessible name. */
  def modes: Signal[String] = text(languageLabels.modes)
  /** The heading of the full source. */
  def sourceHeading: Signal[String] = text(languageLabels.sourceHeading)

  /** Every shared label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)

  /** The label `key` selects for each value of `value`. */
  def select[A](value: Signal[A])(key: A => Key): Signal[String] = value.combineWith(all).map((current, texts) => texts(key(current)))
}

object CodeComponentLabels {
  /** Labels whose text names the language. */
  final case class LanguageLabels(navigation: LanguageMapContentId, modes: LanguageMapContentId, sourceHeading: LanguageMapContentId)

  /** The labels all languages share; each name is its key in the `CodeComponentEditor` or `ClassDiagram` labels. */
  enum Key {
    case ClassDiagramHint, TaskReference
    case PrivateMembers, StructureButtons, Shown, Hidden, FlowchartGutter
    case NoClasses, NoClassesHint
    case ModeClass, ModeFunction, ModeFull
    case ViewFunction, ViewClass, ViewSource, ViewEmpty
    case SelectionHeading, ChooseEntry, ChooseEntryHint, DraftWarning, Unreadable, Transformation, Intrinsics
    case Commit, CommitHint, Committed, CommitAnalysing, CommitWithChanges
    case MergeTitle, MergeDescription, MergeConvert, MergeCancel, ModuleClash

    def entry: LanguageMapContentId = this match {
      case PrivateMembers | StructureButtons => InteractionEditorLabel.ClassDiagram(toString)
      case Shown | Hidden => InteractionEditorLabel.EvaEditor(toString)
      case ClassDiagramHint => InteractionEditorLabel.ClassDiagram("Hint")
      case _ => InteractionEditorLabel.CodeComponentEditor(toString)
    }
  }
}
