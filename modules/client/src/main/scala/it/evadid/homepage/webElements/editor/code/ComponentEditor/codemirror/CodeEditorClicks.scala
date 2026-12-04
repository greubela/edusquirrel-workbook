package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import com.raquo.laminar.api.L.*
import it.evadid.vm.conversion.layer.StructurePath

/** What a code editor reports of the clicks that act beyond it: its green flags and its names clicked with Ctrl or Cmd
  * held.
  */
trait CodeEditorClicks {
  /** The main methods whose green flag was clicked. */
  def mainRuns: EventStream[StructurePath]

  /** The names leading to a definition clicked with Ctrl or Cmd held. */
  def definitionClicks: EventStream[String]
}
