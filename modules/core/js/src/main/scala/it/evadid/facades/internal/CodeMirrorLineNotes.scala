package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import org.scalajs.dom
import scala.scalajs.js

/** A gutter of notes on lines: a warning sign whose title explains the note, e.g. what switching editors or languages
  * changes in the element starting on that line. Each note is `{line, message}` (lines from 1); notes of one line join.
  */
private[evadid] final class CodeMirrorLineNotes {
  import CodeMirrorApi.*

  import CodeMirrorLineNotes.Note

  val effect: EffectType[js.Array[js.Object]] = Libraries.StateEffect.define[js.Array[js.Object]]()

  /** The notes by line, as messages joined by line breaks. */
  private val field: Field[js.Dictionary[String]] = Libraries.StateField.define[js.Dictionary[String]](js.Dynamic.literal(
    create = ((_: State) => js.Dictionary.empty[String]): js.Function1[State, js.Dictionary[String]],
    update = ((notes: js.Dictionary[String], transaction: Transaction) =>
      transaction.effects.toSeq.filter(_.is(effect)).lastOption.fold(notes) { current =>
        val next = js.Dictionary.empty[String]
        current.value.asInstanceOf[js.Array[js.Dynamic]].foreach { note =>
          val line = note.line.asInstanceOf[Double].toInt.toString
          val message = note.message.asInstanceOf[String]
          next.update(line, next.get(line).fold(message)(_ + "\n" + message))
        }
        next
      }): js.Function2[js.Dictionary[String], Transaction, js.Dictionary[String]]
  ))

  val extension: Extension = js.Array[Extension](field, Libraries.gutter(js.Dynamic.literal(
    `class` = "cm-edusquirrel-line-notes",
    lineMarker = ((view: View, line: js.Dynamic) => {
      val number = view.state.doc.lineAt(line.from.asInstanceOf[Int]).number.toString
      view.state.field(field).get(number).map(new Note(_)).orNull
    }): js.Function2[View, js.Dynamic, GutterMarker],
    lineMarkerChange = ((event: ViewUpdate) => event.transactions.exists(_.effects.exists(_.is(effect)))): js.Function1[ViewUpdate, Boolean]
  ))).asInstanceOf[Extension]
}

private object CodeMirrorLineNotes {
  import CodeMirrorApi.*

  /** Defined statically: a JS class nested in a class captures its instance, which the Scala.js optimizer rejects
    * here ("Mismatched size for class captures").
    */
  private class Note(val message: String) extends GutterMarker {
    // Compared by property: a type test on this class can fail before CodeMirror's base class is available.
    override def eq(other: GutterMarker): Boolean = (other.asInstanceOf[js.Dynamic].selectDynamic("message"): Any) match {
      case text: String => text == message
      case _ => false
    }
    override def toDOM(view: View): dom.Element = {
      val sign = dom.document.createElement("span")
      sign.setAttribute("class", "cm-edusquirrel-line-note")
      sign.setAttribute("title", message)
      sign.setAttribute("aria-label", message)
      sign.setAttribute("role", "img")
      sign.textContent = "⚠"
      sign
    }
  }
}
