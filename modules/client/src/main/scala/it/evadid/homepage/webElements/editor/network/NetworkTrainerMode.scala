package it.evadid.homepage.webElements.editor.network

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** What the network trainer does with its network: changing single weights, training it, or testing it, which leaves it
  * as it is; tabs above the drawing ([[it.evadid.homepage.webElements.editor.controls.EditorModes]]).
  */
enum NetworkTrainerMode(val name: String, val icon: UiIcon, val label: LanguageMapContentId) {
  case Weights extends NetworkTrainerMode("weights", UiIcon.Edit, InteractionEditorLabel.NetworkEditor("ModeWeights"))
  case Train extends NetworkTrainerMode("train", UiIcon.StepNext, InteractionEditorLabel.NetworkEditor("ModeTrain"))
  case Test extends NetworkTrainerMode("test", UiIcon.Run, InteractionEditorLabel.NetworkEditor("ModeTest"))
}
