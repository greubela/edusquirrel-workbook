package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** The name under the pointer that leads to a definition while Ctrl or Cmd is held: `{from, to}` in document offsets,
  * marked `cm-edusquirrel-link`; an empty range removes the mark, as does any document change.
  */
private[evadid] final class CodeMirrorLinkMark {

  import CodeMirrorApi.*

  val effect: EffectType[js.Array[Int]] = Libraries.StateEffect.define[js.Array[Int]]()

  val field: Field[DecorationSet] = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
    create = ((_: State) => Libraries.Decoration.none): js.Function1[State, DecorationSet],
    update = ((mark: DecorationSet, transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.map(_.value.asInstanceOf[js.Array[Int]]).fold(
        if transaction.docChanged then Libraries.Decoration.none else mark) { range =>
        val length = transaction.state.doc.length
        val from = range(0).max(0).min(length)
        val to = range(1).max(from).min(length)
        if from == to then Libraries.Decoration.none
        else Libraries.Decoration.set(js.Array(Libraries.Decoration.mark(js.Dynamic.literal(`class` = "cm-edusquirrel-link")).range(from, to)), true)
      }): js.Function2[DecorationSet, Transaction, DecorationSet],
    provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]
  ))
}
