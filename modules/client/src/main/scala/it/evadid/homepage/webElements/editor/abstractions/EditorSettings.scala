package it.evadid.homepage.webElements.editor.abstractions

import com.raquo.laminar.api.L.*
import it.evadid.workbook.session.user.{EvacuationEditorConfig, FractionalCodeEditorConfig}

/** The user's settings an editor works with ([[Editor.settings]]), with the Var it reads and changes them through: a
  * view of the page user's configuration, so that the editor's Settings tab and the settings page change the same
  * setting.
  */
enum EditorSettings {
  /** Eva's structure editors and how programs run. */
  case Programming(config: Var[FractionalCodeEditorConfig])
  /** The evacuation simulators. */
  case Evacuation(config: Var[EvacuationEditorConfig])
}
