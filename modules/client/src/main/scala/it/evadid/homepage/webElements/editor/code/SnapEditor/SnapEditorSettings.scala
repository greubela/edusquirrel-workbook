package it.evadid.homepage.webElements.editor.code.SnapEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.editor.code.EvaEditor.EvaConfigControls
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** Eva's settings of the Snap editor: which [[SnapEditorParts]] around the scripts it shows. The palette and its
  * categories belong to the exercise and are not settings. They write `config`, a view of Eva's configuration Var,
  * whose change rebuilds the editor from the answer.
  */
final case class SnapEditorSettings(config: Var[SnapCodeEditorConfig], labels: SnapEditorSettings.Labels) {
  import SnapEditorSettings.Part

  def controls: Element = div(Part.values.toSeq.map { part =>
    EvaConfigControls.switch(s"snap-${part.toString.toLowerCase}", labels.part(part),
      config.zoomLazy(current => part.of(current.parts))((current, shown) => current.copy(parts = part.set(current.parts, shown))),
      labels.shown, labels.hidden)
  })
}

object SnapEditorSettings {
  /** The parts of the embedded IDE a user may show or hide; the exercise defines the palette. */
  enum Part(val of: SnapEditorParts => Boolean, val set: (SnapEditorParts, Boolean) => SnapEditorParts) {
    case Headline extends Part(_.headline, (parts, shown) => parts.copy(headline = shown))
    case Stage extends Part(_.stage, (parts, shown) => parts.copy(stage = shown))
    case SpriteControls extends Part(_.spriteControls, (parts, shown) => parts.copy(spriteControls = shown))
  }

  final case class Labels(part: Part => Signal[String], shown: Signal[String], hidden: Signal[String])

  object Labels {
    def fromContent(text: LanguageMapContentId => Signal[String]): Labels = Labels(
      part = {
        case Part.Headline => text(InteractionEditorLabel.EvaEditor("SnapHeadline"))
        case Part.Stage => text(InteractionEditorLabel.EvaEditor("SnapStage"))
        case Part.SpriteControls => text(InteractionEditorLabel.EvaEditor("SnapSpriteControls"))
      },
      shown = text(InteractionEditorLabel.EvaEditor("Shown")),
      hidden = text(InteractionEditorLabel.EvaEditor("Hidden")))
  }
}
