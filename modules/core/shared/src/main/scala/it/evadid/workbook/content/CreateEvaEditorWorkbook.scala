package it.evadid.workbook.content

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}
import it.evadid.workbook.elements.structure.WorkbookSection

/** What the Eva page ([[SiteEditor.Eva]]) edits: one free programming exercise in all of Eva's languages with every
  * library and no checks. The page never shows the workbook; it exists so that Eva runs, debugs and keeps the program
  * exactly as in a workbook (answer, history, annotations and the profile's destinations).
  */
object CreateEvaEditorWorkbook extends WorkbookFactory {
  override val workbookId: WorkbookId = WorkbookId("EvaEditor")

  /** The program the page edits; its id names the saved answer. */
  val program: ProgrammingExercise = ProgrammingExercise.free(ElementId("eva-editor-program"),
    ProgrammingEditorConfig.allLibraries.copy(allowedLanguages = Seq(SnapLanguage, Python, Java, EvaLanguage)))

  override def createWorkbook: Workbook = Workbook(workbookId,
    WorkbookMetadata(Set(User.AndreGreubel), Set(), LanguageMapContentId("editorPage/evaTitle"), languages),
    List(WorkbookSection.titled(ElementId("eva-editor"), LanguageMapContentId("editorPage/evaTitle"), List(program))))
}
