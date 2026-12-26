package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import org.scalajs.dom

/** Choosing files: a file `input` (visible with a label, or `hidden` and opened by the owner's button through
  * [[open]]) and an optional drop zone. `chosen` gets the files in their order, never none; the input is cleared after
  * each choice, so choosing the same file again chooses it again. Read the files with `BrowserFiles`. See
  * `docs/architecture/editor-building-blocks.md` (FileChoice).
  */
final class FileChoice(accept: String, multiple: Boolean, chosen: Seq[dom.File] => Unit, hidden: Boolean = false) {
  private val over = Var(false)

  private def choose(files: dom.FileList): Unit = {
    val all = (0 until files.length).map(files(_))
    if all.nonEmpty then chosen(if multiple then all else all.take(1))
  }

  val input: Input = L.input(typ := "file", L.accept := accept, L.multiple := multiple, L.hidden := hidden,
    inContext(field => onChange --> { _ =>
      choose(field.ref.files)
      field.ref.value = ""
    }))

  /** Opens the browser's file choice, for a hidden input. */
  def open(): Unit = input.ref.click()

  /** Whether files are being dragged over the drop zone. */
  val dragging: Signal[Boolean] = over.signal

  /** Makes an element accept dropped files. */
  def dropZone: Seq[Modifier[HtmlElement]] = Seq(
    onDragOver --> { event =>
      event.preventDefault()
      over.set(true)
    },
    onDragLeave --> (_ => over.set(false)),
    onDrop --> { event =>
      event.preventDefault()
      over.set(false)
      Option(event.dataTransfer).flatMap(transfer => Option(transfer.files)).foreach(choose)
    })
}
