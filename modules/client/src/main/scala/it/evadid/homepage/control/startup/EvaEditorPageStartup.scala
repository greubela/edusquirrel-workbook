package it.evadid.homepage.control.startup

import it.evadid.core.util.time.LocalZone
import it.evadid.homepage.webElements.editorPage.EvaEditorPage
import it.evadid.workbook.content.{CreateEvaEditorWorkbook, SingleExercise}
import org.scalajs.dom
import org.scalajs.dom.URLSearchParams


/** Startup of the Eva page (`homepage/editor/eva`, [[EvaEditorPage]]): it opens, without showing it, the workbook of the
  * exercise the page's query names ([[SingleExercise]]) or else [[CreateEvaEditorWorkbook]].
  */
object EvaEditorPageStartup {
  def init(): Unit = {
    val query = new URLSearchParams(dom.window.location.search)
    val address = SingleExercise.Address.fromQuery(name => Option(query.get(name)))
    val found = address.flatMap(SingleExercise.find(_, LocalZone.today()))
    EditorPageStartup.init(found.fold(CreateEvaEditorWorkbook.createEverything)(_.workbook), new EvaEditorPage(_, found.toRight(address)).getDomElement())
  }
}
