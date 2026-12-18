package it.evadid.homepage.webElements.editor.code.EvaEditor.debug

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement

/** An Eva tab's two views, of which `debugging` shows one: its language editor (`edit`) or its debugger (`debug`, a
  * [[ProgramDebugger]]), two separate units sharing nothing but the answer. Each is created when it is shown and released
  * when the other one is (unmounting the editor commits its drafts). Eva's toolbar, settings and commits follow the
  * shown one ([[shown]]).
  */
final class DebuggableEditor(debugging: Signal[Boolean], edit: () => HtmlAppElement, debug: () => HtmlAppElement) extends HtmlAppElement {
  val shown: Signal[HtmlAppElement] = debugging.distinct.map(if _ then debug() else edit())

  override def getDomElement(): Element = div(cls := "eva-editor__views", child <-- shown.map(_.getDomElement()))
}
