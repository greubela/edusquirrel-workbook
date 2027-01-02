package it.evadid.homepage.webElements.editor.mailbox

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, LabelSelection}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.mailbox.*
import java.util.UUID

/** The simulated mailbox of a [[MailboxInteraction]], bound to its central answer state. Grading is not its concern:
  * the renderer places the shared feedback panel beside it and passes the messages a failed check found misplaced
  * and the folder chosen last, which its preview shows too.
  */
case class MailboxEditor(fullInfo: FullInfo, interaction: MailboxInteraction, answer: Var[MailboxState],
    misplacedMails: Signal[Set[String]] = Val(Set.empty), chosenFolder: Var[Option[MailFolder]] = Var(None)) extends Editor[MailboxState] {
  private val controller = new MailboxEditorController(answer, interaction.mails, interaction.allowCompose, chosenFolder = chosenFolder)

  import controller.*
  import MailboxEditor.Label

  private def labelText(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  override def getDomElement(): Element = div(cls := "mail-simulator",
    onUnmountCallback(_ => {
      leaveLink();
      cancelDraft()
    }), completedHovers --> recordHover,
    toolbar, div(cls := "mail-workspace",
      MailboxLists.folders(fullInfo, mailbox, folder.signal, selectFolder),
      MailboxLists.mails(fullInfo, mailbox, folder.signal, misplacedMails, selection.signal, selectMail), readingPane), MailViewer.statusLine(fullInfo, controller))

  override def dismissOnOutsideClick: Boolean = false

  private def action(label: LanguageMapContentId, enabled: Signal[Boolean])(run: => Unit): Element =
    HtmlButtonElement.withLabel(labelText(label), _ => run, enabled.map(e => ButtonState(enabled = e))).getDomElement()

  private val hasSelection = selected.map(_.isDefined)

  /** Moves the selected message; a message cannot move into the folder it is shown in. */
  private def moveAction(label: LanguageMapContentId, target: MailFolder): Element =
    action(label, folder.signal.combineWith(hasSelection).map((f, s) => s && f != target))(moveSelected(target))

  /** Begins a draft from the selected message as it reads now ([[MailViewer.textsNow]]), with its body as plain text. */
  private def draftAction(label: LanguageMapContentId, draftOf: (Mail, MailTexts, String) => MailDraft): Element =
    action(label, hasSelection.map(_ && allowCompose))(selectedNow.foreach { m =>
      val shown = MailViewer.textsNow(fullInfo, m)
      beginDraft(draftOf(m, shown, MailBody.plainText(shown.body, m.bodyHtml)))
    })

  private def toolbar: Element = headerTag(cls := "mail-toolbar",
    action(Label.Compose, Val(allowCompose))(beginDraft(MailDraft())),
    div(cls := "mail-folder-summary",
      strong(text <-- LabelSelection(folder.signal, MailFolder.values.toSeq, (f: MailFolder) => labelText(f.label))(Some(_))),
      span(text <-- mails.combineWith(labelText(Label.MessageCount)).map((ms, label) => label.filledIn(Seq(ms.size.toString))))),
    draftAction(Label.Reply, MailDraft.reply),
    draftAction(Label.Forward, MailDraft.forward),
    moveAction(Label.Mark, MailFolder.MARKED),
    moveAction(Label.Archive, MailFolder.ARCHIVE),
    moveAction(Label.Delete, MailFolder.TRASH),
    action(Label.Unread, selected.combineWith(mailbox).map((m, box) => m.exists(box.isRead)))(unread()),
    moveAction(Label.Restore, MailFolder.INBOX))

  private def readingPane: Element = div(cls := "mail-reading-pane",
    child <-- draft.signal.map(_.isDefined).distinct.combineWith(selected).map { (composing, mail) =>
      if (composing) composeForm(draft.now().get) else viewer(mail)
    })

  private def viewer(mail: Option[Mail]): Element = mail match {
    case None => div(cls := "mail-viewer", h2(text <-- labelText(Label.NoSelection)), p(text <-- labelText(Label.ChooseMail)))
    case Some(m) => MailViewer(fullInfo, controller, m, interaction.account, interaction.imageDirectory)
  }

  private def draftField(label: LanguageMapContentId, initial: String, multiline: Boolean)(update: (MailDraft, String) => MailDraft): Element = {
    val edit = onInput.mapToValue --> (v => draft.update(_.map(update(_, v))))
    labelTag(span(text <-- labelText(label)), if (multiline) textArea(value := initial, edit) else input(value := initial, edit))
  }

  private def composeForm(d: MailDraft): Element = form(cls := "mail-compose",
    onSubmit.preventDefault --> (_ => send(UUID.randomUUID().toString, interaction.account)),
    h2(text <-- labelText(Label.Compose)),
    draftField(Label.To, d.to, multiline = false)((current, v) => current.copy(to = v)),
    draftField(Label.Subject, d.subject, multiline = false)((current, v) => current.copy(subject = v)),
    draftField(Label.Body, d.body, multiline = true)((current, v) => current.copy(body = v)),
    d.attachment.map(a => p(text <-- labelText(Label.Attachment), " ", a)).toList,
    div(button(typ := "submit", text <-- labelText(Label.Send)),
      button(typ := "button", text <-- labelText(Label.Cancel), onClick --> (_ => cancelDraft()))))

}

object MailboxEditor {
  /** The mailbox's static labels. */
  object Label {
    val Archive: LanguageMapContentId = InteractionEditorLabel.MailEditor("Archive")
    val Attachment: LanguageMapContentId = InteractionEditorLabel.MailEditor("Attachment")
    val Body: LanguageMapContentId = InteractionEditorLabel.MailEditor("Body")
    val ChooseMail: LanguageMapContentId = InteractionEditorLabel.MailEditor("ChooseMail")
    val Compose: LanguageMapContentId = InteractionEditorLabel.MailEditor("Compose")
    val Delete: LanguageMapContentId = InteractionEditorLabel.MailEditor("Delete")
    val EmptyFolder: LanguageMapContentId = InteractionEditorLabel.MailEditor("EmptyFolder")
    val Folders: LanguageMapContentId = InteractionEditorLabel.MailEditor("Folders")
    val Forward: LanguageMapContentId = InteractionEditorLabel.MailEditor("Forward")
    val Mark: LanguageMapContentId = InteractionEditorLabel.MailEditor("Mark")
    val MessageCount: LanguageMapContentId = InteractionEditorLabel.MailEditor("MessageCount")
    val NoSelection: LanguageMapContentId = InteractionEditorLabel.MailEditor("NoSelection")
    val Reply: LanguageMapContentId = InteractionEditorLabel.MailEditor("Reply")
    val Restore: LanguageMapContentId = InteractionEditorLabel.MailEditor("Restore")
    val Send: LanguageMapContentId = InteractionEditorLabel.MailEditor("Send")
    val Subject: LanguageMapContentId = InteractionEditorLabel.MailEditor("Subject")
    val To: LanguageMapContentId = InteractionEditorLabel.MailEditor("To")
    val Unread: LanguageMapContentId = InteractionEditorLabel.MailEditor("Unread")
    val Cancel: LanguageMapContentId = InteractionEditorLabel.Editor("Cancel")
  }
}
