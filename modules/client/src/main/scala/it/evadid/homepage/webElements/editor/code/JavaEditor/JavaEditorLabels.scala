package it.evadid.homepage.webElements.editor.code.JavaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels

/** UI strings of the Java component editor, resolved from the `blockeditor` language map: the shared
  * [[component]] labels and those of [[JavaStructureDialog]].
  */
final class JavaEditorLabels(text: String => Signal[String]) {
  import JavaEditorLabels.Key
  val component: CodeComponentLabels =
    CodeComponentLabels(text, CodeComponentLabels.LanguageKeys("javaNavigation", "javaModes", "javaSourceHeading"))

  def apply(key: Key): Signal[String] = text(key.entry)

  /** Every label, so that a state-dependent text is one `map` rather than a switch between label signals. */
  lazy val all: Signal[Map[Key, String]] = Signal.combineSeq(Key.values.toSeq.map(key => apply(key).map(key -> _))).map(_.toMap)
}

object JavaEditorLabels {
  /** Entries of the `blockeditor` language map; each name is its map key. */
  enum Key {
    case javaDelete, javaAddAttribute, javaEditAttribute, javaAttributeName, javaAttributeType, javaInitializer, javaVisibility, javaAddConstructor, javaAssignFields, javaFieldExists
    case javaAddClass, javaAddFunction
    case javaClassName, javaFunctionName, javaReturnType, javaParameters, javaStaticMethod, cancel
    case javaInvalidClassName, javaClassExists, javaClassNotAdded
    case javaInvalidFunctionName, javaMissingReturnType, javaFunctionNotAdded

    def entry: String = toString
  }

  def fromContent(text: LanguageMapContentId => Signal[String]): JavaEditorLabels =
    JavaEditorLabels(key => text(LanguageMapContentId("blockeditor", key)))
}
