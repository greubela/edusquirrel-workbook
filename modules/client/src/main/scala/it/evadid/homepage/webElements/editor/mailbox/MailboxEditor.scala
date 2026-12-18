package it.evadid.homepage.webElements.editor.mailbox

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, LabelSelection}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.elements.display.ResourceLocation
import it.evadid.workbook.interactions.emailSimulator.*
import java.util.UUID

/** The simulated mailbox of a [[MailboxInteraction]], bound to its central answer state. Grading is not its concern:
  * the renderer places the shared feedback panel beside it and passes the messages a failed check found misplaced.
  */
case class MailboxEditor(fullInfo: FullInfo, interaction: MailboxInteraction, answer: Var[MailboxState],
    misplacedMails: Signal[Set[String]] = Val(Set.empty)) extends Editor[MailboxState] {
  private val controller = new MailboxEditorController(answer, interaction.allowCompose)

  import controller.*
  import MailboxEditor.Label

  private def labelText(label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  private def imageUrl(src: String): Option[String] = interaction.imageDirectory.map(directory =>
    fullInfo.contentControl.fileFactory.resolve(ResourceLocation.WorkbookResources, directory + src).asUrlString)

  override def getDomElement(): Element = div(cls := "mail-simulator",
    onUnmountCallback(_ => {
      leaveLink();
      cancelDraft()
    }), completedHovers --> recordHover,
    toolbar, div(cls := "mail-workspace", folderList, mailList, readingPane), statusLine)

  override def dismissOnOutsideClick: Boolean = false

  private def action(label: LanguageMapContentId, enabled: Signal[Boolean])(run: => Unit): Element =
    HtmlButtonElement.withLabel(labelText(label), _ => run, enabled.map(e => ButtonState(enabled = e))).getDomElement()

  private val hasSelection = selected.map(_.isDefined)

  /** Moves the selected message; a message cannot move into the folder it is shown in. */
  private def moveAction(label: LanguageMapContentId, target: MailFolder): Element =
    action(label, folder.signal.combineWith(hasSelection).map((f, s) => s && f != target))(moveSelected(target))

  private def draftAction(label: LanguageMapContentId, draftOf: Mail => MailDraft): Element =
    action(label, hasSelection.map(_ && allowCompose))(selectedNow.foreach(m => beginDraft(draftOf(m))))

  private def toolbar: Element = headerTag(cls := "mail-toolbar",
    action(Label.Compose, Val(allowCompose))(beginDraft(MailDraft())),
    div(cls := "mail-folder-summary",
      strong(text <-- LabelSelection(folder.signal, MailFolder.values.toSeq, (f: MailFolder) => labelText(f.label))(Some(_))),
      span(text <-- mails.combineWith(labelText(Label.MessageCount)).map((ms, label) => label.filledIn(Seq(ms.size.toString))))),
    draftAction(Label.Reply, m => MailDraft.reply(m, MailBody.plainText(m))),
    draftAction(Label.Forward, m => MailDraft.forward(m, MailBody.plainText(m))),
    moveAction(Label.Mark, MailFolder.MARKED),
    moveAction(Label.Archive, MailFolder.ARCHIVE),
    moveAction(Label.Delete, MailFolder.TRASH),
    action(Label.Unread, selected.combineWith(answer.signal).map((m, s) => m.exists(s.isRead)))(unread()),
    moveAction(Label.Restore, MailFolder.INBOX))

  private def folderList: Element = navTag(cls := "mail-folders", aria.label <-- labelText(Label.Folders),
    MailFolder.values.toSeq.map(f => button(typ := "button",
      cls("is-selected") <-- folder.signal.map(_ == f), aria.pressed <-- folder.signal.map(v => (v == f).toString),
      span(MailboxEditor.icons(f)), span(text <-- labelText(f.label)),
      span(cls := "mail-count", text <-- answer.signal.map(_.mailsIn(f).size.toString)),
      onClick --> (_ => selectFolder(f)))))

  private def mailList: Element = div(cls := "mail-list", role := "list",
    children <-- mails.combineWith(selection.signal, answer.signal, misplacedMails).map { (ms, chosen, current, misplaced) =>
      if (ms.isEmpty) List(p(text <-- labelText(Label.EmptyFolder))) else ms.map(m => button(
        typ := "button", cls := "mail-list-item", cls("is-unread") := !current.isRead(m),
        cls("answer-part--wrong") := misplaced(m.id),
        cls("is-selected") := chosen.contains(m.id), aria.pressed := chosen.contains(m.id).toString,
        span(cls := "mail-sender", (if (current.isRead(m)) "" else "● ") + m.senderName),
        span(m.subject), timeTag(m.timestamp), onClick --> (_ => selectMail(m.id))))
    })

  private def readingPane: Element = div(cls := "mail-reading-pane",
    child <-- draft.signal.map(_.isDefined).distinct.combineWith(selected).map { (composing, mail) =>
      if (composing) composeForm(draft.now().get) else viewer(mail)
    })

  private def viewer(mail: Option[Mail]): Element = mail match {
    case None => div(cls := "mail-viewer", h2(text <-- labelText(Label.NoSelection)), p(text <-- labelText(Label.ChooseMail)))
    case Some(m) => div(cls := "mail-viewer",
      headerTag(h2(m.subject), p(strong(m.senderName), " <", m.sender, ">"), p(m.timestamp),
        p(text <-- labelText(Label.To), " ", (if (m.recipients.isEmpty) List(interaction.account) else m.recipients).mkString(", "))),
      MailBody.render(m, imageUrl, pointAtLink(m, _), () => leaveLink(), followLink(m, _)),
      m.attachment.map(a => button(typ := "button", cls := "mail-attachment", text <-- labelText(Label.Attachment), " ", a,
        onClick --> (_ => openAttachment(m, a)))).toList)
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

  private def statusLine: Element = footerTag(cls := "mail-status", role := "status", aria.live := "polite",
    span("🌐 ", text <-- hoverUrl.signal),
    span(text <-- LabelSelection(notice.signal, MailNotice.all, (n: MailNotice) => labelText(n.label))(Some(_))))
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

  val icons: Map[MailFolder, String] = Map(MailFolder.INBOX -> "📥", MailFolder.SENT -> "📤", MailFolder.MARKED -> "★",
    MailFolder.ARCHIVE -> "▣", MailFolder.TRASH -> "♲")
}
