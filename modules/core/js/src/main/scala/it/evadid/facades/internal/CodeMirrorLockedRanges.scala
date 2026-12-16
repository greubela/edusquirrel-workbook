package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** Ranges of the document the reader may not change, e.g. an exercise's locked functions: each `{from, to}` in document
  * offsets, shown with a faint background (`cm-edusquirrel-locked`). A document change moves them until the next set
  * arrives. [[filter]] drops the reader's changes within them; programmatic changes (a new document) apply.
  */
private[evadid] final class CodeMirrorLockedRanges {

  import CodeMirrorApi.*

  val effect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  /** The ranges, sorted and within the document. */
  val ranges: Field[Vector[(Int, Int)]] = Libraries.StateField.define[Vector[(Int, Int)]](js.Dynamic.literal(
    create = ((_: State) => Vector.empty[(Int, Int)]): js.Function1[State, Vector[(Int, Int)]],
    update = ((current: Vector[(Int, Int)], transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(
        if !transaction.docChanged then current
        else current.map((from, to) => (mapped(transaction.changes, from, 1), mapped(transaction.changes, to, -1))).filter(_ < _)
      )(set => read(transaction.state, set.value.asInstanceOf[js.Array[js.Object]]))
      ): js.Function2[Vector[(Int, Int)], Transaction, Vector[(Int, Int)]]
  ))

  private val decorations: Field[DecorationSet] = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
    create = ((_: State) => Libraries.Decoration.none): js.Function1[State, DecorationSet],
    update = ((_: DecorationSet, transaction: Transaction) => Libraries.Decoration.set(js.Array(
      transaction.state.field(ranges).map((from, to) =>
        Libraries.Decoration.mark(js.Dynamic.literal(`class` = "cm-edusquirrel-locked")).range(from, to)) *), true)
      ): js.Function2[DecorationSet, Transaction, DecorationSet],
    provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]
  ))

  /** The fields; with [[filter]], the reader cannot change the ranges. */
  val extension: Extension = js.Array[Extension](ranges, decorations)

  /** Drops changes within the ranges unless `programmatic`: CodeMirror suppresses changes in the returned ranges. */
  def filter(programmatic: () => Boolean): Extension =
    Libraries.EditorState.changeFilter.of(((transaction: Transaction) => {
      val locked = transaction.startState.field(ranges)
      if programmatic() || locked.isEmpty then true: js.Any
      else js.Array(locked.flatMap((from, to) => Seq(from, to)) *): js.Any
    }): js.Function1[Transaction, js.Any])

  private def mapped(changes: Changes, position: Int, association: Int): Int =
    changes.mapPos(position, association, 0).asInstanceOf[Int]

  private def read(state: State, raw: js.Array[js.Object]): Vector[(Int, Int)] = {
    val length = state.doc.length
    raw.toVector.map { item =>
      val range = item.asInstanceOf[js.Dynamic]
      val from = range.from.asInstanceOf[Double].toInt.max(0).min(length)
      (from, range.to.asInstanceOf[Double].toInt.max(from).min(length))
    }.filter(_ < _).sorted
  }
}
