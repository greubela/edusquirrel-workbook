package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.homepage.webElements.editor.code.ComponentEditor.JavaEditor.JavaComponentLanguage
import it.evadid.homepage.webElements.editor.code.ComponentEditor.PythonEditor.PythonComponentLanguage
import it.evadid.homepage.webElements.editor.code.BlockEditor.BlockProgramEditor
import it.evadid.homepage.webElements.editor.abstractions.WebEditorConfig
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditor
import it.evadid.homepage.webElements.editor.code.SnapEditor.SnapCodeEditorConfig
import it.evadid.homepage.webElements.editor.config.FractionalCodeEditorConfig

/** Eva's languages, the Snap editor's configuration and that of the Java and Python structure editors, which
  * observe [[fractionalConfig]] through a view of Eva's configuration Var.
  */
case class EvaEditorConfig(
                            enabledLanguages: Seq[ProgrammingLanguage] = List(SnapLanguage, Python, Java, EvaLanguage),
                            snapConfig: SnapCodeEditorConfig = SnapCodeEditorConfig.PythonCompatibleTesting,
                            fractionalConfig: FractionalCodeEditorConfig = FractionalCodeEditorConfig.Default,
                            /** Whether the project upload and download are offered ([[EditorProgramOutputSideTab.transfers]]). */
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
      case _ => None
    }
}
