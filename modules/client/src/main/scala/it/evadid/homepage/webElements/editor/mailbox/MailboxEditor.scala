package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.workbook.abstractions.TypeOfTextDisplay
import it.evadid.workbook.interactions.emailSimulator.*

/** The simulated mailbox of a [[MailboxInteraction]], bound to its central answer state. Grading is not its concern:
  * the renderer places the shared feedback panel beside it and passes the messages a failed check found misplaced.
  */
case class MailboxEditor(fullInfo: FullInfo, interaction: MailboxInteraction, state: Var[MailboxState],
                         misplacedMails: Signal[Set[String]] = Val(Set.empty)) extends HtmlAppElement {
  private val controller = new MailboxEditorController(state, interaction.allowCompose)
  import controller.*

  private def labelText(label: LanguageMapContentId): Signal[String] = laminarHelper(fullInfo).plaintextStringSignal(label)
  private def labelText(key: String): Signal[String] = labelText(MailboxLabel(key))
  private def imageUrl(src: String): Option[String] = interaction.imageDirectory.map(directory =>
    fullInfo.contentControl.fileFactory.resolveFromTypeAndLanguageMapContent(
      TypeOfTextDisplay.URL_RELATIVE_TO_WORKBOOK_RESOURCES, directory + src).asUrlString)

  override def getDomElement(): Element = div(cls := "mail-simulator",
    onUnmountCallback(_ => { leaveLink(); cancelDraft() }), completedHovers --> recordHover,
    toolbar, div(cls := "mail-workspace", folderList, mailList, readingPane), statusLine)
  override def dismissOnOutsideClick: Boolean = false

  private def action(key: String, enabled: Signal[Boolean])(run: => Unit): Element = button(
    typ := "button", text <-- labelText(key), disabled <-- enabled.map(!_), onClick --> (_ => run))
  private val hasSelection = selected.map(_.isDefined)
  /** Moves the selected message; a message cannot move into the folder it is shown in. */
  private def moveAction(key: String, target: MailFolder): Element =
    action(key, folder.signal.combineWith(hasSelection).map((f, s) => s && f != target))(moveSelected(target))
  private def draftAction(key: String, draftOf: Mail => MailDraft): Element =
    action(key, hasSelection.map(_ && allowCompose))(selectedNow.foreach(m => beginDraft(draftOf(m))))

  private def toolbar: Element = headerTag(cls := "mail-toolbar",
    action("compose", Val(allowCompose))(beginDraft(MailDraft())),
    div(cls := "mail-folder-summary",
      strong(text <-- LabelSelection(folder.signal, MailFolder.values.toSeq, (f: MailFolder) => labelText(f.label))(Some(_))),
      span(text <-- mails.combineWith(labelText("messageCount")).map((ms, label) => label.replace("{count}", ms.size.toString)))),
    draftAction("reply", m => MailDraft.reply(m, MailBody.plainText(m))),
    draftAction("forward", m => MailDraft.forward(m, MailBody.plainText(m))),
    moveAction("mark", MailFolder.MARKED),
    moveAction("archive", MailFolder.ARCHIVE),
    moveAction("delete", MailFolder.TRASH),
    action("unread", selected.combineWith(state.signal).map((m, s) => m.exists(s.isRead)))(unread()),
    moveAction("restore", MailFolder.INBOX))

  private def folderList: Element = navTag(cls := "mail-folders", aria.label <-- labelText("folders"),
    MailFolder.values.toSeq.map(f => button(typ := "button",
      cls("is-selected") <-- folder.signal.map(_ == f), aria.pressed <-- folder.signal.map(v => (v == f).toString),
      span(MailboxEditor.icons(f)), span(text <-- labelText(f.label)),
      span(cls := "mail-count", text <-- state.signal.map(_.mailsIn(f).size.toString)),
      onClick --> (_ => selectFolder(f)))))

  private def mailList: Element = div(cls := "mail-list", role := "list",
    children <-- mails.combineWith(selection.signal, state.signal, misplacedMails).map { (ms, chosen, current, misplaced) =>
      if (ms.isEmpty) List(p(text <-- labelText("emptyFolder"))) else ms.map(m => button(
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
    case None => div(cls := "mail-viewer", h2(text <-- labelText("noSelection")), p(text <-- labelText("chooseMail")))
    case Some(m) => div(cls := "mail-viewer",
      headerTag(h2(m.subject), p(strong(m.senderName), " <", m.sender, ">"), p(m.timestamp),
        p(text <-- labelText("to"), " ", (if (m.recipients.isEmpty) List(interaction.account) else m.recipients).mkString(", "))),
      MailBody.render(m, imageUrl, pointAtLink(m, _), () => leaveLink(), followLink(m, _)),
      m.attachment.map(a => button(typ := "button", cls := "mail-attachment", text <-- labelText("attachment"), " ", a,
        onClick --> (_ => openAttachment(m, a)))).toList)
  }

  private def draftField(key: String, initial: String, multiline: Boolean)(update: (MailDraft, String) => MailDraft): Element = {
    val edit = onInput.mapToValue --> (v => draft.update(_.map(update(_, v))))
    label(span(text <-- labelText(key)), if (multiline) textArea(value := initial, edit) else input(value := initial, edit))
  }

  private def composeForm(d: MailDraft): Element = form(cls := "mail-compose",
    onSubmit.preventDefault --> (_ => send(java.util.UUID.randomUUID().toString, interaction.account)),
    h2(text <-- labelText("compose")),
    draftField("to", d.to, multiline = false)((current, v) => current.copy(to = v)),
    draftField("subject", d.subject, multiline = false)((current, v) => current.copy(subject = v)),
    draftField("body", d.body, multiline = true)((current, v) => current.copy(body = v)),
    d.attachment.map(a => p(text <-- labelText("attachment"), " ", a)).toList,
    div(button(typ := "submit", text <-- labelText("send")),
      button(typ := "button", text <-- labelText("cancel"), onClick --> (_ => cancelDraft()))))

  private def statusLine: Element = footerTag(cls := "mail-status", role := "status", aria.live := "polite",
    span("🌐 ", text <-- hoverUrl.signal),
    span(text <-- LabelSelection(notice.signal, MailNotice.all, (n: MailNotice) => labelText(n.label))(Some(_))))
}

object MailboxEditor {
  val icons: Map[MailFolder, String] = Map(MailFolder.INBOX -> "📥", MailFolder.SENT -> "📤", MailFolder.MARKED -> "★",
    MailFolder.ARCHIVE -> "▣", MailFolder.TRASH -> "♲")
}
