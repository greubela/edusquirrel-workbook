package it.evadid.homepage.webElements.editor.code.eva

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement

/** What an Eva tab shows: its language editor, or the program run instead of written, in its debugger
  * ([[debug.ProgramDebugger]]) or its live mode ([[live.LiveBench]]).
  */
enum EditorView {
  case Edit, Debug, Live
}

/** An Eva tab's views, of which `view` shows one, made by `of`: separate units sharing nothing but the answer. Each is
  * created when it is shown and released when another one is (unmounting the editor commits its drafts). Eva's toolbar,
  * settings and commits follow the shown one ([[shown]]).
  */
final class EditorViews(view: Signal[EditorView], of: EditorView => HtmlAppElement) extends HtmlAppElement {
  val shown: Signal[HtmlAppElement] = view.distinct.map(of)

  override def getDomElement(): Element = div(cls := "eva-editor__views", child <-- shown.map(_.getDomElement()))
}
