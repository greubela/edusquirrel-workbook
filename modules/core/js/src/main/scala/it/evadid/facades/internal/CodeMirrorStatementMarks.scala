package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** Statements marked on whole lines: each mark is `{startLine, endLine, kind}` (1-based lines, `kind` `hovered` or
  * `chosen`), drawn as the line class `cm-edusquirrel-statement--<kind>` on each of its lines. A set replaces the
  * previous marks; a document change removes them until the next set arrives.
  */
private[evadid] final class CodeMirrorStatementMarks {

  import CodeMirrorApi.*

  val effect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  val field: Field[DecorationSet] = Libraries.StateField.define[DecorationSet](js.Dynamic.literal(
    create = ((_: State) => Libraries.Decoration.none): js.Function1[State, DecorationSet],
    update = ((marks: DecorationSet, transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption
        .fold(if transaction.docChanged then Libraries.Decoration.none else marks)(current =>
          build(transaction.state, current.value.asInstanceOf[js.Array[js.Object]]))
      ): js.Function2[DecorationSet, Transaction, DecorationSet],
    provide = ((value: Field[DecorationSet]) => Libraries.EditorView.decorations.from(value)): js.Function1[Field[DecorationSet], Extension]
  ))

  private def build(state: State, raw: js.Array[js.Object]): DecorationSet = {
    val lines = state.doc.lines
    val ranges = js.Array[js.Object]()
    raw.foreach { item =>
      val mark = item.asInstanceOf[js.Dynamic]
      val first = mark.startLine.asInstanceOf[Double].toInt.max(1).min(lines)
      val last = mark.endLine.asInstanceOf[Double].toInt.max(first).min(lines)
      val kind = if mark.kind.asInstanceOf[String] == "chosen" then "chosen" else "hovered"
      (first to last).foreach(number => ranges.push(Libraries.Decoration.line(js.Dynamic.literal(
        `class` = s"cm-edusquirrel-statement cm-edusquirrel-statement--$kind")).range(state.doc.line(number).from)))
    }
    Libraries.Decoration.set(ranges, true)
  }
}
