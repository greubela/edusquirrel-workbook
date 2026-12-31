package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import scala.scalajs.js

/** Statements marked on whole lines: each mark is `{startLine, endLine, kind}` (1-based lines, `kind` `hovered`, `chosen`,
  * `called` or `executed`), drawn as the line class [[CodeMirrorStatementMarks.lineClass]] on each of its lines. A set replaces the
  * previous marks; a document change removes them until the next set arrives.
  */
private[evadid] final class CodeMirrorStatementMarks extends CodeMirrorEffectDecorations[js.Array[js.Object]](movesWithText = false) {

  import CodeMirrorApi.*

  protected def build(state: State, raw: js.Array[js.Object]): DecorationSet = {
    val lines = state.doc.lines
    val ranges = js.Array[js.Object]()
    raw.foreach { item =>
      val mark = item.asInstanceOf[js.Dynamic]
      val first = mark.startLine.asInstanceOf[Double].toInt.max(1).min(lines)
      val last = mark.endLine.asInstanceOf[Double].toInt.max(first).min(lines)
      val kind = mark.kind.asInstanceOf[String] match {
        case known@("chosen" | "executed" | "called") => known
        case _ => "hovered"
      }
      (first to last).foreach(number => ranges.push(Libraries.Decoration.line(js.Dynamic.literal(
        `class` = s"cm-edusquirrel-statement ${CodeMirrorStatementMarks.lineClass(kind)}")).range(state.doc.line(number).from)))
    }
    Libraries.Decoration.set(ranges, true)
  }
}

private[evadid] object CodeMirrorStatementMarks {
  /** The class of the lines a mark of `kind` lies on. */
  def lineClass(kind: String): String = s"cm-edusquirrel-statement--$kind"
}
