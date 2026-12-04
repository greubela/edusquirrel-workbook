package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import org.scalajs.dom
import scala.scalajs.js

/** A gutter of green flags, each running a main method from its first line. Each flag is
  * `{line, title, label, icon, description, warned, disabled}` (lines from 1; the first flag of a line wins): a button
  * holding the icon at `icon`, with `title` as its tooltip, `label` as its name and `description` as its accessible
  * description, marked while `warned` (running rewrites code first) and disabled while `disabled` (what running
  * executes is analysed or cannot run; the shared `run-entry` class greys it out). The button carries its line as
  * `data-line`; the editor's host handles its clicks. CodeMirror hides its gutters from assistive technology, so the buttons stay out of the tab order: the
  * class diagram's flags are the accessible ones.
  */
private[evadid] final class CodeMirrorRunFlags {
  import CodeMirrorApi.*

  import CodeMirrorRunFlags.Flag

  val effect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  /** The flags by line. */
  private val field: Field[js.Dictionary[js.Dynamic]] = Libraries.StateField.define[js.Dictionary[js.Dynamic]](js.Dynamic.literal(
    create = ((_: State) => js.Dictionary.empty[js.Dynamic]): js.Function1[State, js.Dictionary[js.Dynamic]],
    update = ((flags: js.Dictionary[js.Dynamic], transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(flags) { current =>
        val next = js.Dictionary.empty[js.Dynamic]
        current.value.asInstanceOf[js.Array[js.Dynamic]].foreach { flag =>
          val line = flag.line.asInstanceOf[Double].toInt.toString
          if !next.contains(line) then next.update(line, flag)
        }
        next
      }): js.Function2[js.Dictionary[js.Dynamic], Transaction, js.Dictionary[js.Dynamic]]
  ))

  val extension: Extension = js.Array[Extension](field, Libraries.gutter(js.Dynamic.literal(
    `class` = "cm-edusquirrel-run-flags",
    lineMarker = ((view: View, line: js.Dynamic) => {
      val number = view.state.doc.lineAt(line.from.asInstanceOf[Int]).number.toString
      view.state.field(field).get(number).map(flag => new Flag(number, flag.title.asInstanceOf[String], flag.label.asInstanceOf[String],
        flag.icon.asInstanceOf[String], flag.description.asInstanceOf[js.UndefOr[String]].getOrElse(""),
        flag.warned.asInstanceOf[js.UndefOr[Boolean]].getOrElse(false), flag.disabled.asInstanceOf[js.UndefOr[Boolean]].getOrElse(false))).orNull
    }): js.Function2[View, js.Dynamic, GutterMarker],
    lineMarkerChange = ((event: ViewUpdate) => event.transactions.exists(_.effects.exists(_.is(effect)))): js.Function1[ViewUpdate, Boolean]
  ))).asInstanceOf[Extension]
}

private object CodeMirrorRunFlags {
  import CodeMirrorApi.*

  /** Defined statically, like [[CodeMirrorLineNotes]]' notes: a JS class nested in a class captures its instance. */
  private class Flag(val line: String, val title: String, val label: String, val icon: String, val description: String,
      val warned: Boolean, val disabled: Boolean) extends GutterMarker {
    // Compared by property: a type test on this class can fail before CodeMirror's base class is available.
    override def eq(other: GutterMarker): Boolean = {
      val that = other.asInstanceOf[js.Dynamic]
      Seq[(String, Any)]("line" -> line, "title" -> title, "label" -> label, "icon" -> icon, "description" -> description,
        "warned" -> warned, "disabled" -> disabled).forall((name, value) => (that.selectDynamic(name): Any) == value)
    }
    override def toDOM(view: View): dom.Element = {
      val button = dom.document.createElement("button")
      button.setAttribute("type", "button")
      button.setAttribute("class", "run-entry cm-edusquirrel-run-flag" + (if warned then " cm-edusquirrel-run-flag--warning" else ""))
      button.setAttribute("data-line", line)
      button.setAttribute("tabindex", "-1")
      button.setAttribute("title", title)
      button.setAttribute("aria-label", label)
      if description.nonEmpty then button.setAttribute("aria-description", description)
      if disabled then button.setAttribute("disabled", "")
      // As UiIcon renders a logo: the icon keeps its own colours.
      val image = dom.document.createElement("span")
      image.setAttribute("class", "ui-icon ui-icon--logo")
      image.setAttribute("aria-hidden", "true")
      image.setAttribute("style", s"--icon: url(\"$icon\")")
      button.appendChild(image)
      button
    }
  }
}
