package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*

/** A language editor whose editing modes join Eva's language tabs in its single toolbar line. Each control group is
  * an `eva-editor__segments` group styled like the tabs; settings belong in [[EvaConfigControls]] instead.
  */
trait EvaToolbarControls {
  /** Created once per editor; Eva shows it while the editor is selected. */
  def toolbarControls: Element
}

object EvaToolbarControls {
  /** A segmented group of `buttons` with an accessible name, styled like Eva's language tabs. */
  def segments(label: Signal[String], groupRole: String, buttons: Seq[Element]): Element =
    div(cls := "eva-editor__segments", role := groupRole, aria.label <-- label, buttons)
}
