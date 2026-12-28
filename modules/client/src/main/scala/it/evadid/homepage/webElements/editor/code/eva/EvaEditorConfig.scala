package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.homepage.webElements.editor.code.component.javaeditor.JavaComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.arduinoeditor.ArduinoComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.pythoneditor.PythonComponentLanguage
import it.evadid.homepage.webElements.editor.code.block.BlockProgramEditor
import it.evadid.homepage.webElements.editor.abstractions.WebEditorConfig
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditor
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig
import it.evadid.workbook.interactions.programming.ProgrammingEditorConfig
import it.evadid.vm.conversion.{LanguageProfile, ProgramView}

/** Eva's languages and the Snap editor's configuration for one exercise. It is built in one place from what the task
  * allows ([[forExercise]]); what the user prefers (the structure editors' configuration with the flowchart gutter, the
  * programming and display language) is the user's, which stays across exercises
  * ([[EvaEditorEnvironment.structureEditorConfig]]), and editors read it from there.
  */
case class EvaEditorConfig(
    enabledLanguages: Seq[ProgrammingLanguage] = List(SnapLanguage, Python, Java, EvaLanguage),
    snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig.PythonCompatibleTesting,

    /** Whether the project upload and download are offered ([[EvaProjectControls.transfers]]). */
    projectUpload: Boolean = true,
    projectDownload: Boolean = true
) extends WebEditorConfig {

  override protected def additionalCssClasses: List[String] = List()
}

object EvaEditorConfig {
  def Default: EvaEditorConfig = EvaEditorConfig()

  /** The one place an exercise's configuration becomes Eva's: its languages, Snap palette and project transfers. */
  def forExercise(task: ProgrammingEditorConfig): EvaEditorConfig =
    EvaEditorConfig(enabledLanguages = task.allowedLanguages, snapConfig = SnapCodeEditorConfig.forProgramming(task),
      projectUpload = task.projectUpload, projectDownload = task.projectDownload)

  /** The language choices of `languages` that have an editor, in their order: the editor of the language's view
    * ([[LanguageProfile.view]]), for text the language's code component. Editors receive logging, labels, the display
    * language and the structure editors' configuration through their [[EvaEditorTab.Binding]] when created, so only the
    * languages and Snap's configuration determine the tabs.
    */
  def tabs(languages: Seq[ProgrammingLanguage], snapConfig: SnapCodeEditorConfig): Seq[EvaEditorTab] =
    languages.distinct.flatMap(language => LanguageProfile.of(language).flatMap(_.view match {
      case ProgramView.Text => codeComponents.find(_.language == language)
      case ProgramView.SnapBlocks => Some(SnapCodeEditor.forEvaTab(snapConfig))
      case ProgramView.EvaBlocks => Some(BlockProgramEditor.forEvaTab())
    }))

  /** The code component of each text language with one: its structure dialogs and headings need the DOM. */
  private val codeComponents: Seq[EvaEditorTab] =
    Seq(PythonComponentLanguage.forEvaTab, JavaComponentLanguage.forEvaTab, ArduinoComponentLanguage.forEvaTab)
}
