package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** Decorations the editor sets as a whole through [[effect]]: the last value set in a transaction replaces them
  * ([[build]]); otherwise a document change moves them along (`movesWithText`) or removes them until the next set.
  * Diagnostics, change marks, statement marks and the link mark are its kinds.
  */
private[evadid] abstract class CodeMirrorEffectDecorations[A](movesWithText: Boolean) {

  import CodeMirrorApi.*

  /** The decorations for a set `value` in `state`. */
  protected def build(state: State, value: A): DecorationSet

  final val effect: EffectType[A] = Libraries.StateEffect.define[A]()

  final val field: Field[DecorationSet] = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
    create = ((_: State) => Libraries.Decoration.none): js.Function1[State, DecorationSet],
    update = ((current: DecorationSet, transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(
        if movesWithText then current.map(transaction.changes)
        else if transaction.docChanged then Libraries.Decoration.none
        else current
      )(set => build(transaction.state, set.value.asInstanceOf[A]))
      ): js.Function2[DecorationSet, Transaction, DecorationSet],
    provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]
  ))
}
