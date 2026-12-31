package it.evadid.homepage.webElements.editorPage

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.basic.HtmlProgrammingExerciseRenderer
import it.evadid.homepage.workbook.htmlRenderer.workbookEditors.WorkbookEvaEditor
import it.evadid.workbook.content.{CreateEvaEditorWorkbook, SiteEditor}
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.sync.UpdateImportance

/** Eva as a tool of its own without an exercise ([[EditorPage.free]]): Eva edits the program of
  * [[CreateEvaEditorWorkbook]], created as in a workbook ([[WorkbookEvaEditor]]) so that it runs, debugs and keeps its
  * history alike (Eva shows the answer's history in its toolbar, [[it.evadid.homepage.webElements.editor.code.eva.EvaEditor.showsHistory]]).
  */
object EvaEditorPage {
  def apply(fullInfo: FullInfo, missing: Boolean): HtmlElement = {
    val program = CreateEvaEditorWorkbook.program
    EditorPage.free(fullInfo, SiteEditor.Eva, "evaTitle", missing, WorkbookEvaEditor(fullInfo, program, fullInfo.interactions.boundVar(program, UpdateImportance.MAJOR),
      HtmlProgrammingExerciseRenderer.config(program)))
  }
}
