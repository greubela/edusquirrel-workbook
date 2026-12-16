package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import org.scalajs.dom
import scala.scalajs.js

/** One gutter of line markers: a line's green flag first, then a single warning sign summarising its warnings, then a
  * single information sign summarising its information.
  *
  * Flags are `{line, title, label, icon, description, warning, warningIcon, disabled}` (lines from 1; the first flag of a line
  * wins): a button that runs a main method from its first line, holding the icon at `icon`, with `title` as its tooltip,
  * `label` as its name and `description` as its accessible description, disabled while `disabled` (what running
  * executes is analysed or cannot run; the shared `run-entry` class greys it out). A nonempty `warning` (running
  * rewrites code first) marks it. The button carries its line as `data-line`; the editor's host handles its clicks.
  * CodeMirror hides its gutters from assistive technology, so the buttons stay out of the tab order: the class
  * diagram's flags are the accessible ones.
  *
  * Notes are `{line, message, severity, icon}`, e.g. what switching editors or languages changes in the element starting
  * on that line. A line's flag warning and notes share one sign, drawn as the single-colour icon at their `icon` (the
  * flag's `warningIcon`), whose title lists them separated by blank lines. Notes of `severity` "info" (e.g. the shared
  * built-ins the line's code means) share a neutral sign instead, drawn alike: they are no warning and do not make the
  * warning sign appear. Every sign has the flag's box.
  */
private[evadid] final class CodeMirrorLineMarkers {

  import CodeMirrorApi.*
  import CodeMirrorLineMarkers.Marker

  val flagsEffect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()
  val notesEffect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  /** Entries by line, the latest list of `effect` replacing them; `keep` chooses each line's entries from its list. */
  private def byLine(effect: EffectType[js.Array[js.Object]], keep: (js.Array[js.Dynamic], js.Dynamic) => Boolean): Field[js.Dictionary[js.Array[js.Dynamic]]] =
    Libraries.StateField.define[js.Dictionary[js.Array[js.Dynamic]]](js.Dynamic.literal(
      create = ((_: State) => js.Dictionary.empty[js.Array[js.Dynamic]]): js.Function1[State, js.Dictionary[js.Array[js.Dynamic]]],
      update = ((entries: js.Dictionary[js.Array[js.Dynamic]], transaction: Transaction) =>
        transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(entries) { current =>
          val all = current.value.asInstanceOf[js.Array[js.Dynamic]].toSeq
          js.Dictionary(all.groupBy(_.line.asInstanceOf[Double].toInt.toString).toSeq.map { (line, values) =>
            line -> js.Array(values.foldLeft(Vector.empty[js.Dynamic])((kept, value) =>
              if keep(js.Array(kept *), value) then kept :+ value else kept) *)
          } *)
        }): js.Function2[js.Dictionary[js.Array[js.Dynamic]], Transaction, js.Dictionary[js.Array[js.Dynamic]]]
    ))

  private val flags = byLine(flagsEffect, (kept, _) => kept.isEmpty)
  private val notes = byLine(notesEffect, (_, _) => true)

  val extension: Extension = js.Array[Extension](flags, notes, Libraries.gutter(js.Dynamic.literal(
    `class` = "cm-edusquirrel-line-markers",
    lineMarker = ((view: View, line: js.Dynamic) => {
      val number = view.state.doc.lineAt(line.from.asInstanceOf[Int]).number.toString

      def text(value: js.Dynamic, name: String) = value.selectDynamic(name).asInstanceOf[js.UndefOr[String]].getOrElse("")

      val flag = view.state.field(flags).get(number).flatMap(_.headOption)
      val (information, warningNotes) = view.state.field(notes).get(number).toSeq.flatMap(_.toSeq).filter(text(_, "message").nonEmpty)
        .partition(text(_, "severity") == "info")
      val warned = flag.filter(text(_, "warning").nonEmpty)
      val messages = warned.map(text(_, "warning")).toSeq ++ warningNotes.map(text(_, "message"))
      val warningIcon = (warningNotes.map(text(_, "icon")) ++ warned.map(text(_, "warningIcon"))).find(_.nonEmpty).getOrElse("")
      if flag.isEmpty && messages.isEmpty && information.isEmpty then null
      else new Marker(number, flag.fold("")(text(_, "title")), flag.fold("")(text(_, "label")), flag.fold("")(text(_, "icon")),
        flag.fold("")(text(_, "description")), flag.exists(value => text(value, "warning").nonEmpty),
        flag.exists(_.disabled.asInstanceOf[js.UndefOr[Boolean]].getOrElse(false)), flag.nonEmpty, messages.mkString("\n\n"),
        warningIcon, information.map(text(_, "message")).mkString("\n\n"), information.headOption.fold("")(text(_, "icon")))
    }): js.Function2[View, js.Dynamic, GutterMarker],
    lineMarkerChange = ((event: ViewUpdate) =>
      event.transactions.exists(_.effects.exists(effect => effect.is(flagsEffect) || effect.is(notesEffect)))
      ): js.Function1[ViewUpdate, Boolean]
  ))).asInstanceOf[Extension]
}

private object CodeMirrorLineMarkers {

  import CodeMirrorApi.*

  /** Defined statically: a JS class nested in a class captures its instance, which the Scala.js optimizer rejects
    * ("Mismatched size for class captures").
    */
  private class Marker(val line: String, val title: String, val label: String, val icon: String, val description: String,
      val warned: Boolean, val disabled: Boolean, val flagged: Boolean, val warnings: String, val warningIcon: String,
      val information: String, val informationIcon: String) extends GutterMarker {
    // Compared by property: a type test on this class can fail before CodeMirror's base class is available.
    override def eq(other: GutterMarker): Boolean = {
      val that = other.asInstanceOf[js.Dynamic]
      Seq[(String, Any)]("line" -> line, "title" -> title, "label" -> label, "icon" -> icon, "description" -> description,
        "warned" -> warned, "disabled" -> disabled, "flagged" -> flagged, "warnings" -> warnings, "warningIcon" -> warningIcon, "information" -> information,
        "informationIcon" -> informationIcon)
        .forall((name, value) => (that.selectDynamic(name): Any) == value)
    }

    override def toDOM(view: View): dom.Element = {
      val markers = dom.document.createElement("span")
      markers.setAttribute("class", "cm-edusquirrel-line-marker")
      if flagged then markers.appendChild(flag())
      if warnings.nonEmpty then markers.appendChild(sign("cm-edusquirrel-line-note", warnings, warningIcon))
      if information.nonEmpty then markers.appendChild(sign("cm-edusquirrel-line-info", information, informationIcon))
      markers
    }

    /** A sign of class `classes` in the flag's box, showing the single-colour icon at `iconUrl` (as UiIcon renders one: a
      * mask in the sign's text colour), whose tooltip and accessible name are `text`.
      */
    private def sign(classes: String, text: String, iconUrl: String): dom.Element = {
      val icon = dom.document.createElement("span")
      icon.setAttribute("class", "ui-icon")
      icon.setAttribute("style", s"--icon: url(\"$iconUrl\")")
      val element = dom.document.createElement("span")
      element.setAttribute("class", s"cm-edusquirrel-line-sign $classes")
      element.setAttribute("title", text)
      element.setAttribute("aria-label", text)
      element.setAttribute("role", "img")
      icon.setAttribute("aria-hidden", "true")
      element.appendChild(icon)
      element
    }

    private def flag(): dom.Element = {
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
