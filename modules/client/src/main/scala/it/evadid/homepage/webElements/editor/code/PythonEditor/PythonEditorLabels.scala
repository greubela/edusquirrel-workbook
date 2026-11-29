package it.evadid.homepage.webElements.editor.code.PythonEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.component.CodeComponentLabels

/** UI strings of the Python component editor from the `blockeditor` language map: the shared [[component]] labels
  * and, by map key, those of [[PythonStructureDialog]].
  */
final class PythonEditorLabels(text: LanguageMapContentId => Signal[String]) {
  def apply(key: String): Signal[String] = text(LanguageMapContentId("blockeditor", key))

  val component: CodeComponentLabels =
    CodeComponentLabels(apply, CodeComponentLabels.LanguageKeys("pythonNavigation", "pythonModes", "pythonSourceHeading"))
}
