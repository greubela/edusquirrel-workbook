package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*

/** A language editor with a class diagram, shown by [[EditorClassDiagramSideTab]] while the editor is selected. The
  * diagram observes the editor's answer and selection, so it outlives switching side tabs.
  */
trait EvaClassDiagramControls {
  /** Creates the diagram's section; called each time the class diagram tab shows it. */
  def classDiagram: Element

  /** Emits when the user does something the diagram follows, such as choosing an editing mode, so Eva shows it. */
  def diagramRequests: EventStream[Unit]
}
