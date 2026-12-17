package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import org.scalajs.dom
import scala.scalajs.js

/** Marks of uncommitted changes: a faint background on added (`added`) and changed (`changed`) characters, and a thin
  * marker where characters were removed (`removed`, an empty range). Each mark is `{from, to, kind}` in document
  * offsets; a document change moves them until the next set arrives.
  */
private[evadid] final class CodeMirrorChangeMarks extends CodeMirrorEffectDecorations[js.Array[js.Object]](movesWithText = true) {

  import CodeMirrorApi.*

  protected def build(state: State, raw: js.Array[js.Object]): DecorationSet = {
    val length = state.doc.length
    val ranges = js.Array[js.Object]()
    raw.foreach { item =>
      val mark = item.asInstanceOf[js.Dynamic]
      val from = (mark.from.asInstanceOf[Double].toInt).max(0).min(length)
      val to = (mark.to.asInstanceOf[Double].toInt).max(from).min(length)
      val kind = mark.kind.asInstanceOf[String] match {
        case "added" => "added"
        case "removed" => "removed"
        case _ => "changed"
      }
      if from == to then ranges.push(Libraries.Decoration.widget(js.Dynamic.literal(widget = new Removed, side = 1)).range(from))
      else ranges.push(Libraries.Decoration.mark(js.Dynamic.literal(`class` = s"cm-edusquirrel-uncommitted cm-edusquirrel-uncommitted-$kind"))
        .range(from, to))
    }
    Libraries.Decoration.set(ranges, true)
  }

  /** Where removed characters were. */
  private class Removed extends WidgetType {
    val removedMarker: Boolean = true

    // Compared by property: a type test on this class can fail before CodeMirror's base class is available.
    override def eq(other: WidgetType): Boolean = (other.asInstanceOf[js.Dynamic].selectDynamic("removedMarker"): Any) match {
      case flag: Boolean => flag
      case _ => false
    }

    override def toDOM(view: View): dom.Element = {
      val marker = dom.document.createElement("span")
      marker.setAttribute("class", "cm-edusquirrel-uncommitted-removed")
      marker.setAttribute("aria-hidden", "true")
      marker
    }
  }
}
