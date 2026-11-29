package it.evadid.homepage.webElements.editor.code.component

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.code.EvaEditor.uml.UmlStructureSelector
import it.evadid.homepage.webElements.editor.code.program.SourceWarningLabels

/** UI strings of [[CodeComponentEditor]], resolved from the `blockeditor` language map: the shared [[Key]]s and
  * the entries naming the language (`languageKeys`).
  */
final class CodeComponentLabels(text: String => Signal[String], languageKeys: CodeComponentLabels.LanguageKeys) {
  import CodeComponentLabels.Key
  val warnings: SourceWarningLabels = SourceWarningLabels(text)
  val uml: UmlStructureSelector.OriginLabels = UmlStructureSelector.OriginLabels(text)

  def apply(key: Key): Signal[String] = text(key.entry)

  /** The diagram's accessible name, e.g. "Java classes and members". */
  def navigation: Signal[String] = text(languageKeys.navigation)
  /** The mode tabs' accessible name. */
  def modes: Signal[String] = text(languageKeys.modes)
  /** The heading of the full source. */
  def sourceHeading: Signal[String] = text(languageKeys.sourceHeading)

  /** Every shared label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)

  /** The label `key` selects for each value of `value`. */
  def select[A](value: Signal[A])(key: A => Key): Signal[String] = value.combineWith(all).map((current, texts) => texts(key(current)))
}

object CodeComponentLabels {
  /** Map entries whose text names the language. */
  final case class LanguageKeys(navigation: String, modes: String, sourceHeading: String)

  /** Entries of the `blockeditor` language map shared by all languages; each name is its map key. */
  enum Key {
    case javaShowClasses, javaHideClasses, classDiagram, classDiagramHint, javaTaskReference
    case javaNoClasses, javaNoClassesHint
    case javaModeClass, javaModeFunction, javaModeFull
    case javaViewFunction, javaViewClass, javaViewSource, javaViewEmpty
    case javaSelectionHeading, javaEditsKept, javaChooseEntry, javaChooseEntryHint, javaDraftWarning

    def entry: String = toString
  }
}
