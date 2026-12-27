package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.homepage.webElements.editor.code.component.javaeditor.JavaComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.arduinoeditor.ArduinoComponentLanguage
import it.evadid.homepage.webElements.editor.code.component.pythoneditor.PythonComponentLanguage
import it.evadid.homepage.webElements.editor.code.block.BlockProgramEditor
import it.evadid.homepage.webElements.editor.abstractions.WebEditorConfig
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditor
import it.evadid.homepage.webElements.editor.code.snap.SnapCodeEditorConfig

/** Eva's languages and the Snap editor's configuration for one exercise. The Java and Python structure editors'
  * configuration is the user's, which stays across exercises ([[EvaEditorEnvironment.structureEditorConfig]]).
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

  /** The language choices of `languages` that have an editor, in their order. Editors receive logging, labels, the
    * display language and the structure editors' configuration through their [[EvaEditorTab.Binding]] when created, so
    * only the languages and Snap's configuration determine the tabs.
    */
  def tabs(languages: Seq[ProgrammingLanguage], snapConfig: SnapCodeEditorConfig): Seq[EvaEditorTab] =
    languages.distinct.flatMap {
      case Python => Some(PythonComponentLanguage.forEvaTab)
      case SnapLanguage => Some(SnapCodeEditor.forEvaTab(snapConfig))
      case Java => Some(JavaComponentLanguage.forEvaTab)
      case EvaLanguage => Some(BlockProgramEditor.forEvaTab())
      case ArduinoC => Some(ArduinoComponentLanguage.forEvaTab)
      case _ => None
    }
}
