package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaEditorLabels, EvaSideTab}

/** The class diagram of the selected language editor ([[EvaClassDiagramControls]]) beside Eva, its classes on top of
  * each other; choosing an entry opens it in the editor.
  */
final class EditorClassDiagramSideTab(selectedEditor: Signal[Option[HtmlAppElement]], labels: EvaEditorLabels) extends EvaSideTab {
  override val tabKey: String = EditorClassDiagramSideTab.key
  override def caption(context: Any): Signal[String] = labels.classDiagramTab
  override def icon: UiIcon = UiIcon.ClassDiagram

  override protected def body: Modifier[HtmlElement] = child <-- selectedEditor.map {
    case Some(editor: EvaClassDiagramControls) => editor.classDiagram
    case _ => p(child.text <-- labels.noClassDiagram)
  }
}

object EditorClassDiagramSideTab {
  val key: String = "eva-class-diagram"
}
