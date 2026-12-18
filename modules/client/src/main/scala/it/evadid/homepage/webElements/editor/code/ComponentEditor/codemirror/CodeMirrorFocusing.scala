package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import com.raquo.laminar.api.L.*
import it.evadid.facades.CodeMirror.CodeMirrorHandle

import scala.scalajs.js

/** Shows a [[CodeMirrorFocusing.Focus]] in the native editor `native`: the focused range as usual and every other line
  * faint, the given ranges folded once the owner is shown focused, the focused range unfolded each time the focus moves.
  * A focus applies only while the native document is its text (the document may hold typing not written yet).
  */
private[codemirror] final class CodeMirrorFocusing(native: CodeMirrorHandle) {

  import CodeMirrorFocusing.{Focus, range}

  /** The owner folded around its focus, the focus last unfolded, and whether the native editor shows a focus (an editor
    * never focused is never asked to clear one).
    */
  private val foldedFor = Var(Option.empty[String])
  private val unfoldedFocus = Var(Option.empty[String])
  private val showsFocus = Var(false)

  /** Shows `focus`, after the native document took the text it belongs to. */
  def show(focus: Option[Focus]): Unit = focus match {
    case None => if showsFocus.now() then {
      showsFocus.set(false)
      native.setFocus(null)
    }
    case Some(found) if found.text == native.getDoc() =>
      showsFocus.set(found.focused.nonEmpty)
      native.setFocus(found.focused.fold[js.Any](null)(range))
      // The other functions fold once the owner is shown focused on one of them; the reader's unfolding stays.
      if found.focus.isEmpty then foldedFor.set(None)
      else if !foldedFor.now().contains(found.owner) && found.folded.nonEmpty then {
        foldedFor.set(Some(found.owner))
        native.fold(js.Array(found.folded.map(range) *))
      }
      if unfoldedFocus.now() != found.focus then {
        unfoldedFocus.set(found.focus)
        found.focused.foreach((from, to) => native.unfold(from, to))
      }
    case _ => ()
  }

  /** Folds what `focus` folds around its focus again (`fold`), or unfolds everything. */
  def request(fold: Boolean, focus: Option[Focus]): Unit =
    if !fold then native.unfoldAll()
    else focus.filter(_.text == native.getDoc()).foreach(found => native.fold(js.Array(found.folded.map(range) *)))
}

object CodeMirrorFocusing {
  private def range(bounds: (Int, Int)): js.Object = js.Dynamic.literal(from = bounds._1, to = bounds._2)

  /** The focus of a structure editor's code in its document `text`: the range `focused` (of the function `focus`) is
    * shown as usual, every line outside it faint. Each of the ranges `folded` (the other functions) folds where
    * CodeMirror folds code within it, each time the owner `owner` is shown focused anew.
    */
  final case class Focus(text: String, owner: String, focus: Option[String], focused: Option[(Int, Int)], folded: Seq[(Int, Int)])
}
