package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import org.scalajs.dom
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import scala.concurrent.ExecutionContext
import scala.scalajs.js

/** One gutter of line markers: a line's green flag first, then a single warning sign summarising its errors and warnings, then a
  * single information sign summarising its information.
  *
  * Flags are `{line, title, label, icon, description, warning, warningIcon, disabled}` (lines from 1; the first flag of a line
  * wins): a button that runs a main method from its first line, holding the icon at `icon`, with `title` as its tooltip,
  * `label` as its name and `description` as its accessible description, disabled while `disabled` (what running
  * executes is analysed or cannot run; the shared `run-entry` class greys it out). A nonempty `warning` (running
  * rewrites code first) marks it. The button carries its flag's line as `data-line`; the editor's host handles its clicks.
  * CodeMirror hides its gutters from assistive technology, so the editor's host says the notes' messages and the buttons stay out of the tab order: the class
  * diagram's flags are the accessible ones.
  *
  * Notes are `{line, message, severity, icon}`, e.g. what switching editors or languages changes in the element starting
  * on that line. A line's flag warning and notes share one sign, drawn as the single-colour icon at their `icon` (the
  * flag's `warningIcon`), one error (`severity` "error") among them making it an error's. Notes of `severity` "info" (e.g. the shared
  * built-ins the line's code means) share a neutral sign instead, drawn alike: they are no warning and do not make the
  * warning sign appear. Every sign has the flag's box. It carries its messages, separated by blank lines, as
  * `data-warning`, `data-error` and `data-info`, which the editor's host shows while the sign is hovered.
  *
  * Flags, warning signs and information signs keep a column each, so a lone sign stands where its kind stands on
  * every other line: a line lacking a kind that another line of the document has holds an empty slot there.
  */
private[evadid] final class CodeMirrorLineMarkers {

  import CodeMirrorApi.*
  import CodeMirrorLineMarkers.Marker

  val flagsEffect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()
  val notesEffect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  /** Entries by line, the latest list of `effect` replacing them; `keep` chooses each line's entries from its list. Until
    * the next list they stay at the text of their line while the document changes, as the diagnostics do.
    */
  private def byLine(effect: EffectType[js.Array[js.Object]], keep: (js.Array[js.Dynamic], js.Dynamic) => Boolean): Field[js.Dictionary[js.Array[js.Dynamic]]] =
    Libraries.StateField.define[js.Dictionary[js.Array[js.Dynamic]]](js.Dynamic.literal(
      create = ((_: State) => js.Dictionary.empty[js.Array[js.Dynamic]]): js.Function1[State, js.Dictionary[js.Array[js.Dynamic]]],
      update = ((entries: js.Dictionary[js.Array[js.Dynamic]], transaction: Transaction) =>
        transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(if transaction.docChanged then moved(entries, transaction) else entries) { current =>
          val all = current.value.asInstanceOf[js.Array[js.Dynamic]].toSeq
          js.Dictionary(all.groupBy(_.line.asInstanceOf[Double].toInt.toString).toSeq.map { (line, values) =>
            line -> js.Array(values.foldLeft(Vector.empty[js.Dynamic])((kept, value) =>
              if keep(js.Array(kept *), value) then kept :+ value else kept) *)
          } *)
        }): js.Function2[js.Dictionary[js.Array[js.Dynamic]], Transaction, js.Dictionary[js.Array[js.Dynamic]]]
    ))

  /** `entries` at the lines their lines' starts have after `transaction`, those of joined lines together; none where the
    * start was deleted.
    */
  private def moved(entries: js.Dictionary[js.Array[js.Dynamic]], transaction: Transaction): js.Dictionary[js.Array[js.Dynamic]] = {
    val (before, after) = (transaction.startState.doc, transaction.newDoc)
    js.Dictionary(entries.toSeq.filter(_._1.toInt <= before.lines).sortBy(_._1.toInt)
      .flatMap((line, values) => Option(transaction.changes.mapPos(before.line(line.toInt).from, 1, Libraries.MapMode.TrackDel).asInstanceOf[Integer])
        .map(start => after.lineAt(start).number.toString -> values))
      .groupMap(_._1)(_._2).toSeq.map((line, values) => line -> js.Array(values.flatMap(_.toSeq) *)) *)
  }

  private val flags = byLine(flagsEffect, (kept, _) => kept.isEmpty)
  private val notes = byLine(notesEffect, (_, _) => true)

  private def text(value: js.Dynamic, name: String) = value.selectDynamic(name).asInstanceOf[js.UndefOr[String]].getOrElse("")

  private def isError(note: js.Dynamic): Boolean = text(note, "severity") == "error"

  /** `notes` with a message, split into information and the errors and warnings. */
  private def informationAndWarnings(notes: Seq[js.Dynamic]): (Seq[js.Dynamic], Seq[js.Dynamic]) =
    notes.filter(text(_, "message").nonEmpty).partition(text(_, "severity") == "info")

  private type Markers = (js.Dictionary[js.Array[js.Dynamic]], js.Dictionary[js.Array[js.Dynamic]])

  /** The columns of the latest flags and notes; JavaScript dictionaries compare by identity, as CodeMirror keeps a
    * field's value until it changes.
    */
  private val columnsOf = EvaDataCache[Markers, String](ConsoleLogger("CodeMirror line marker columns"),
    SyncCacheFunction { (currentFlags, currentNotes) =>
      val allFlags = currentFlags.values.flatMap(_.headOption).toSeq
      val (information, warningNotes) = informationAndWarnings(currentNotes.values.flatMap(_.toSeq).toSeq)
      (if allFlags.nonEmpty then "f" else "") +
        (if warningNotes.nonEmpty || allFlags.exists(text(_, "warning").nonEmpty) then "w" else "") +
        (if information.nonEmpty then "i" else "")
    }, capacity = Some(1))

  /** The columns the document's markers need, in order: "f" for flags, "w" for warning signs, "i" for information signs. */
  private def columns(state: State): String =
    columnsOf.tryLoadingSync((state.field(flags), state.field(notes)))(using ExecutionContext.global).get

  val extension: Extension = js.Array[Extension](flags, notes, Libraries.gutter(js.Dynamic.literal(
    `class` = "cm-edusquirrel-line-markers",
    lineMarker = ((view: View, line: js.Dynamic) => {
      val number = view.state.doc.lineAt(line.from.asInstanceOf[Int]).number.toString

      val flag = view.state.field(flags).get(number).flatMap(_.headOption)
      val (information, warningNotes) = informationAndWarnings(view.state.field(notes).get(number).toSeq.flatMap(_.toSeq))
      val warned = flag.filter(text(_, "warning").nonEmpty)
      val (errors, others) = warningNotes.partition(isError)
      val warnings = warned.map(text(_, "warning")).toSeq ++ others.map(text(_, "message"))
      val warningIcon = ((errors ++ others).map(text(_, "icon")) ++ warned.map(text(_, "warningIcon"))).find(_.nonEmpty).getOrElse("")
      if flag.isEmpty && warningNotes.isEmpty && warned.isEmpty && information.isEmpty then null
      else new Marker(flag.fold(number)(_.line.toString), flag.fold("")(text(_, "title")), flag.fold("")(text(_, "label")), flag.fold("")(text(_, "icon")),
        flag.fold("")(text(_, "description")), flag.exists(value => text(value, "warning").nonEmpty),
        flag.exists(_.disabled.asInstanceOf[js.UndefOr[Boolean]].getOrElse(false)), flag.nonEmpty, warnings.mkString("\n\n"), errors.map(text(_, "message")).mkString("\n\n"),
        warningIcon, information.map(text(_, "message")).mkString("\n\n"), information.headOption.fold("")(text(_, "icon")),
        columns(view.state))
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
      val warned: Boolean, val disabled: Boolean, val flagged: Boolean, val warnings: String, val errors: String, val warningIcon: String,
      val information: String, val informationIcon: String, val columns: String) extends GutterMarker {
    // Compared by property: a type test on this class can fail before CodeMirror's base class is available.
    override def eq(other: GutterMarker): Boolean = {
      val that = other.asInstanceOf[js.Dynamic]
      Seq[(String, Any)]("line" -> line, "title" -> title, "label" -> label, "icon" -> icon, "description" -> description,
        "warned" -> warned, "disabled" -> disabled, "flagged" -> flagged, "warnings" -> warnings, "errors" -> errors, "warningIcon" -> warningIcon, "information" -> information,
        "informationIcon" -> informationIcon, "columns" -> columns)
        .forall((name, value) => (that.selectDynamic(name): Any) == value)
    }

    override def toDOM(view: View): dom.Element = {
      val markers = dom.document.createElement("span")
      markers.setAttribute("class", "cm-edusquirrel-line-marker")
      columns.foreach {
        case 'f' => markers.appendChild(if flagged then flag() else slot())
        case 'w' => markers.appendChild(if warnings.isEmpty && errors.isEmpty then slot()
        else sign(if errors.nonEmpty then "cm-edusquirrel-line-error" else "cm-edusquirrel-line-note", Seq("warning" -> warnings, "error" -> errors), warningIcon))
        case _ => markers.appendChild(if information.nonEmpty then sign("cm-edusquirrel-line-info", Seq("info" -> information), informationIcon) else slot())
      }
      markers
    }

    /** An empty column: as wide as a sign, so the line's other signs stand in their kind's column. */
    private def slot(): dom.Element = {
      val element = dom.document.createElement("span")
      element.setAttribute("class", "cm-edusquirrel-line-slot")
      element.setAttribute("aria-hidden", "true")
      element
    }

    /** A sign of class `classes` in the flag's box, showing the single-colour icon at `iconUrl` (as UiIcon renders one: a
      * mask in the sign's text colour), carrying `messages` by severity; they are its accessible name.
      */
    private def sign(classes: String, messages: Seq[(String, String)], iconUrl: String): dom.Element = {
      val icon = dom.document.createElement("span")
      icon.setAttribute("class", "ui-icon")
      icon.setAttribute("style", s"--icon: url(\"$iconUrl\")")
      val element = dom.document.createElement("span")
      element.setAttribute("class", s"cm-edusquirrel-line-sign $classes")
      val said = messages.filter(_._2.nonEmpty)
      said.foreach((severity, text) => element.setAttribute(s"data-$severity", text))
      element.setAttribute("aria-label", said.map(_._2).mkString("\n\n"))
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
