package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** The name under the pointer that leads to a definition while Ctrl or Cmd is held: `{from, to}` in document offsets,
  * marked `cm-edusquirrel-link`; an empty range removes the mark, as does any document change.
  */
private[evadid] final class CodeMirrorLinkMark extends CodeMirrorEffectDecorations[js.Array[Int]](movesWithText = false) {

  import CodeMirrorApi.*

  protected def build(state: State, range: js.Array[Int]): DecorationSet = {
    val length = state.doc.length
    val from = range(0).max(0).min(length)
    val to = range(1).max(from).min(length)
    if from == to then Libraries.Decoration.none
    else Libraries.Decoration.set(js.Array(Libraries.Decoration.mark(js.Dynamic.literal(`class` = "cm-edusquirrel-link")).range(from, to)), true)
  }
}
