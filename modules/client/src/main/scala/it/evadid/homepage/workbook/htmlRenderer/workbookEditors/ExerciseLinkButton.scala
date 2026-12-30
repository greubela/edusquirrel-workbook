package it.evadid.homepage.workbook.htmlRenderer.workbookEditors

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.LocalZone
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages
import it.evadid.homepage.webElements.basic.{ConfirmingButton, UiIcon}
import it.evadid.workbook.abstractions.{InteractionEditorLabel, InteractionFormat, WorkbookInteractionElement, WorkbookLabel}
import it.evadid.workbook.content.SingleExercise

/** Copies the link that opens `exercise` on its own on its editor's page (`homepage/editor/…`, [[SingleExercise]]), where
  * the open workbook offers one, so that teachers can hand out a single exercise. The button names itself with
  * `caption` and confirms the copy as every [[ConfirmingButton]] does; where the browser refuses to copy, its tooltip shows
  * the link.
  */
object ExerciseLinkButton {
  def apply(fullInfo: FullInfo, exercise: WorkbookInteractionElement[? <: InteractionFormat], caption: LanguageMapContentId,
      modifiers: Modifier[Button]*): Modifier[HtmlElement] =
    child.maybe <-- fullInfo.signals.workbook
      .map(_.flatMap(info => SingleExercise.addressOf(info.loadedWorkbook.workbookId, exercise, LocalZone.today()))).distinct
      .map(_.map(address => element(fullInfo, SitePages.url(address.href), caption, modifiers)))

  private def element(fullInfo: FullInfo, target: String, caption: LanguageMapContentId, modifiers: Seq[Modifier[Button]]): Element = {
    def label(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)
    ConfirmingButton.copying(UiIcon.Link, () => target, ConfirmingButton.Labels(label(InteractionEditorLabel.ProgrammingEditor("CopyLink")),
        label(WorkbookLabel.Clipboard("Copied")),
        label(InteractionEditorLabel.ProgrammingEditor("LinkCopyFailed")).map(_.filledIn(Seq(target)))),
      cls := "exercise-link", span(child.text <-- label(caption)), modifiers)
  }
}
