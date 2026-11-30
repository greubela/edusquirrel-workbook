package it.evadid.homepage.webElements.editor.config

import it.evadid.core.datastructures.font.AppFont
import it.evadid.homepage.webElements.editor.abstractions.WebEditorConfig

/** The flowchart gutter is shown by default for Python and Java programs accepted by the shared parsers. */
case class CodeMirrorEditorConfig(showFlowchartGutter: Boolean = true, editorFont: AppFont = AppFont("JetBrains Mono", 14))
    extends WebEditorConfig {
  override protected def additionalCssClasses: List[String] = List("code-editor")
}

object CodeMirrorEditorConfig {
  val Default: CodeMirrorEditorConfig = CodeMirrorEditorConfig()
}
