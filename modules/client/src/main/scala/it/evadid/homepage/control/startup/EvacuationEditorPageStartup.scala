package it.evadid.homepage.control.startup

import it.evadid.homepage.webElements.editorPage.EvacuationEditorPage
import it.evadid.workbook.content.CreateEvacuationEditorWorkbook

/** Startup of the evacuation page (`homepage/editor/evacuation`, [[EvacuationEditorPage]]) on
  * [[CreateEvacuationEditorWorkbook]].
  */
object EvacuationEditorPageStartup {
  def init(): Unit =
    EditorPageStartup.init(CreateEvacuationEditorWorkbook.createEverything, new EvacuationEditorPage(_).getDomElement())
}
