package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** The focus of a structure editor's code: one range `{from, to}` of the document (a function) shown as usual, every
  * line outside it faint (`cm-edusquirrel-unfocused`); no range shows all lines alike. A document change moves the range
  * until the next set arrives.
  *
  * Folding uses CodeMirror's own fold state, which its fold gutter, placeholders and keys share: the bundle exports no
  * fold effects, so folds are what its keymap's fold-code and unfold-all commands dispatch, run on a stand-in view that
  * only records ([[folded]], [[fold]]).
  */
private[evadid] final class CodeMirrorFocus {

  import CodeMirrorApi.*

  val effect: EffectType[js.Any] = Libraries.StateEffect.define[js.Any]()

  private val range: Field[Option[(Int, Int)]] = Libraries.StateField.define[Option[(Int, Int)]](js.Dynamic.literal(
    create = ((_: State) => Option.empty[(Int, Int)]): js.Function1[State, Option[(Int, Int)]],
    update = ((current: Option[(Int, Int)], transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(
        if !transaction.docChanged then current
        else current.map((from, to) => (mapped(transaction.changes, from, -1), mapped(transaction.changes, to, 1)))
      )(set => read(transaction.state, set.value))
      ): js.Function2[Option[(Int, Int)], Transaction, Option[(Int, Int)]]
  ))

  private val decorations: Field[DecorationSet] = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
    create = ((_: State) => Libraries.Decoration.none): js.Function1[State, DecorationSet],
    update = ((current: DecorationSet, transaction: Transaction) => {
      val focused = transaction.state.field(range)
      if !transaction.docChanged && focused == transaction.startState.field(range) then current
      else focused.fold(Libraries.Decoration.none) { (from, to) =>
        val doc = transaction.state.doc
        val (first, last) = (doc.lineAt(from).number, doc.lineAt(to).number)
        Libraries.Decoration.set(js.Array((1 to doc.lines).filter(line => line < first || line > last).map(line =>
          Libraries.Decoration.line(js.Dynamic.literal(`class` = "cm-edusquirrel-unfocused")).range(doc.line(line).from)) *), false)
      }
    }): js.Function2[DecorationSet, Transaction, DecorationSet],
    provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]
  ))

  val extension: Extension = js.Array[Extension](range, decorations)

  /** The focused range of `state`. */
  def focused(state: State): Option[(Int, Int)] = state.field(range)

  /** The keymap command bound to `key` (CodeMirror's fold keymap). */
  private def command(key: String): js.Function1[js.Any, Boolean] =
    Libraries.foldKeymap.find(_.asInstanceOf[js.Dynamic].key.asInstanceOf[js.UndefOr[String]].contains(key))
      .get.asInstanceOf[js.Dynamic].run.asInstanceOf[js.Function1[js.Any, Boolean]]

  /** The effects `run` dispatches on a stand-in for a view of `state` that records instead of dispatching. */
  private def recorded(state: State, run: js.Function1[js.Any, Boolean]): Seq[Effect[js.Any]] = {
    val effects = js.Array[Effect[js.Any]]()
    val standIn = js.Dynamic.literal(
      state = state,
      lineBlockAt = ((position: Int) => {
        val line = state.doc.lineAt(position)
        js.Dynamic.literal(from = line.from, to = line.to)
      }): js.Function1[Int, js.Any],
      dispatch = ((spec: js.Dynamic) => spec.effects.asInstanceOf[js.UndefOr[js.Any]].foreach {
        case found: js.Array[?] => found.foreach(effect => effects.push(effect.asInstanceOf[Effect[js.Any]]))
        case one => effects.push(one.asInstanceOf[Effect[js.Any]])
      }): js.Function1[js.Dynamic, Unit])
    run(standIn)
    effects.toSeq
  }

  private def typeOf(effect: Effect[js.Any]): EffectType[js.Any] = effect.asInstanceOf[js.Dynamic].selectDynamic("type").asInstanceOf[EffectType[js.Any]]

  private def bounds(effect: Effect[js.Any]): (Int, Int) = {
    val value = effect.value.asInstanceOf[js.Dynamic]
    (value.from.asInstanceOf[Int], value.to.asInstanceOf[Int])
  }

  /** The folded ranges of `state`, with the effects that unfold them. */
  def folded(state: State): Seq[((Int, Int), Effect[js.Any])] = recorded(state, command("Ctrl-Alt-]")).map(effect => bounds(effect) -> effect)

  /** Whether `transaction` unfolds a range of its start state, and where that range begins. */
  def unfoldedBy(transaction: Transaction): Seq[Int] = folded(transaction.startState).headOption.toSeq.flatMap { (_, sample) =>
    val unfold = typeOf(sample)
    transaction.effects.toSeq.filter(_.is(unfold)).map(bounds(_)._1)
  }

  /** The effects folding, within each of `extents` of `state`, the first range CodeMirror folds (its fold-code command
    * at the start of a line of the extent) that ends within the extent and is not folded yet.
    */
  def fold(state: State, extents: Seq[(Int, Int)]): Seq[js.Any] = {
    val already = folded(state).map(_._1)
    val doc = state.doc
    extents.filter((from, to) => 0 <= from && from < to && to <= doc.length).flatMap { (from, to) =>
      (doc.lineAt(from).number to doc.lineAt(to).number).iterator.flatMap { line =>
        val placed = state.update(js.Dynamic.literal(selection = js.Dynamic.literal(anchor = doc.line(line).from))).state
        recorded(placed, command("Ctrl-Shift-[")).headOption
      }.find { effect =>
        val (start, end) = bounds(effect)
        end <= to && !already.exists((foldedFrom, foldedTo) => foldedFrom <= start && end <= foldedTo)
      }
    }
  }

  /** The effects unfolding the folded ranges of `state` that meet `[from, to]`. */
  def unfold(state: State, from: Int, to: Int): Seq[js.Any] =
    folded(state).collect { case ((start, end), effect) if start <= to && from <= end => effect }

  private def mapped(changes: Changes, position: Int, association: Int): Int =
    changes.mapPos(position, association, 0).asInstanceOf[Int]

  private def read(state: State, raw: js.Any): Option[(Int, Int)] =
    Option(raw).filterNot(js.isUndefined).map { value =>
      val found = value.asInstanceOf[js.Dynamic]
      val length = state.doc.length
      val from = found.from.asInstanceOf[Double].toInt.max(0).min(length)
      (from, found.to.asInstanceOf[Double].toInt.max(from).min(length))
    }
}
