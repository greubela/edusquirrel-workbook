package it.evadid.homepage.webElements.editor.MailEditor

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.emailSimulator.*

/** The fullscreen mailbox of both mail interactions, bound to the central answer state. */
case class MailEditor(fullInfo: FullInfo, underlyingVar: Var[MailEditorState], account: String = "opa.jürgen@gmail.com",
                      allowCompose: Boolean = true) extends HtmlAppElement {
  private val controller = new MailEditorController(underlyingVar, allowCompose)
  import controller.*
  private def labelText(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(s"emailSimulator/$key"))
  private def action(key: String, enabled: Signal[Boolean])(run: => Unit): Element = button(
    typ := "button", text <-- labelText(key), disabled <-- enabled.map(!_), onClick --> (_ => run))
  private val hasSelection = selected.map(_.isDefined)
  /** Moves the selected message; a message cannot move into the folder it is shown in. */
  private def moveAction(key: String, target: MailFolder): Element =
    action(key, folder.signal.combineWith(hasSelection).map((f, s) => s && f != target))(moveSelected(target))
  private def editDraft(d: MailDraft): Element = form(
    cls := "mail-compose",
    onSubmit.preventDefault --> (_ => send(java.util.UUID.randomUUID().toString, account)),
    h2(text <-- labelText("compose")),
    label(span(text <-- labelText("to")), input(value := d.to,
      onInput.mapToValue --> (v => draft.update(_.map(_.copy(to = v)))))),
    label(span(text <-- labelText("subject")), input(value := d.subject,
      onInput.mapToValue --> (v => draft.update(_.map(_.copy(subject = v)))))),
    label(span(text <-- labelText("body")), textArea(value := d.body,
      onInput.mapToValue --> (v => draft.update(_.map(_.copy(body = v)))))),
    d.attachment.map(a => p(text <-- labelText("attachment"), " ", a)).toList,
    div(button(typ := "submit", text <-- labelText("send")),
      button(typ := "button", text <-- labelText("cancel"), onClick --> (_ => cancelDraft())))
  )
  private def viewer(mail: Option[Mail]): Element = mail match {
    case None => div(cls := "mail-viewer", h2(text <-- labelText("noSelection")), p(text <-- labelText("chooseMail")))
    case Some(m) => div(cls := "mail-viewer",
      headerTag(h2(m.subject), p(strong(m.senderName), " <", m.sender, ">"),
        p(m.timestamp), p(text <-- labelText("to"), " ", (if (m.recipients.isEmpty) List(account) else m.recipients).mkString(", "))),
      MailBody.render(m, hoverUrl, followLink(m, _)),
      m.attachment.map(a => button(typ := "button", cls := "mail-attachment", text <-- labelText("attachment"), " ", a,
        onClick --> (_ => openAttachment(m, a)))).toList)
  }
  override def getDomElement(): Element = div(onUnmountCallback(_ => unmount()),
    cls := "mail-simulator",
    headerTag(cls := "mail-toolbar",
      action("compose", Val(allowCompose))(beginDraft(MailDraft())),
      div(cls := "mail-folder-summary", strong(text <-- LabelSelection(folder.signal, MailFolder.values.toSeq, (f: MailFolder) => labelText(f.labelKey))(Some(_))),
        span(text <-- mails.combineWith(labelText("messageCount")).map((ms, label) => label.replace("{count}", ms.size.toString)))),
      action("reply", hasSelection.map(_ && allowCompose))(selectedNow.foreach(m => beginDraft(MailDraft.reply(m, MailBody.plainText(m))))),
      action("forward", hasSelection.map(_ && allowCompose))(selectedNow.foreach(m => beginDraft(MailDraft.forward(m, MailBody.plainText(m))))),
      moveAction("mark", MailFolder.MARKED),
      moveAction("progress", MailFolder.IN_PROGRESS),
      moveAction("finish", MailFolder.FINISHED),
      moveAction("archive", MailFolder.ARCHIVE),
      moveAction("delete", MailFolder.TRASH),
      action("unread", selected.combineWith(underlyingVar.signal).map((m, s) => m.exists(s.isRead)))(unread()),
      moveAction("restore", MailFolder.INBOX)
    ),
    div(cls := "mail-workspace",
      navTag(cls := "mail-folders", aria.label <-- labelText("folders"),
        MailFolder.values.toSeq.map { f => button(
          typ := "button", cls("is-selected") <-- folder.signal.map(_ == f),
          aria.pressed <-- folder.signal.map(v => (v == f).toString), span(MailEditor.icons(f)), span(text <-- labelText(f.labelKey)),
          span(cls := "mail-count", text <-- underlyingVar.signal.map(_.mailsIn(f).size.toString)),
          onClick --> (_ => selectFolder(f))) }),
      div(cls := "mail-list", role := "list", children <-- mails.combineWith(selection.signal, underlyingVar.signal).map { (ms, chosen, state) =>
        if (ms.isEmpty) List(p(text <-- labelText("emptyFolder"))) else ms.map(m => button(
          typ := "button", cls := "mail-list-item", cls("is-unread") := !state.isRead(m),
          cls("is-selected") := chosen.contains(m.id), aria.pressed := chosen.contains(m.id).toString,
          span(cls := "mail-sender", (if (state.isRead(m)) "" else "● ") + m.senderName),
          span(m.subject), timeTag(m.timestamp), onClick --> (_ => selectMail(m.id))))
      }),
      div(cls := "mail-reading-pane",
        child <-- draft.signal.map(_.isDefined).distinct.combineWith(selected).map { (composing, mail) =>
          if (composing) editDraft(draft.now().get) else viewer(mail)
        })
    ),
    footerTag(cls := "mail-status", role := "status", aria.live := "polite",
      span("🌐 ", text <-- hoverUrl.signal),
      span(text <-- LabelSelection(notice.signal, "simulation" +: MailEditorController.notices, labelText)(key =>
        Some(if (key.isEmpty) "simulation" else key)))
    ),
    div(cls := "mail-feedback",
      action("check", underlyingVar.signal.map(_.sortingResult.total > 0))(showFeedback.set(true)),
      child <-- showFeedback.signal.combineWith(underlyingVar.signal).map { (show, state) =>
        val r = state.sortingResult
        if (!show) span() else p(
          text <-- labelText(if (!r.completed) "sortFirst" else if (r.passed) "passed" else "tryAgain"),
          s" (${r.correct}/${r.total})")
      })
  )
  override def dismissOnOutsideClick: Boolean = false
  private def unmount(): Unit = { hoverUrl.set(""); cancelDraft() }
}

object MailEditor {
  val icons: Map[MailFolder, String] = Map(MailFolder.INBOX -> "📥", MailFolder.SENT -> "📤", MailFolder.MARKED -> "★",
    MailFolder.IN_PROGRESS -> "⏳", MailFolder.FINISHED -> "✔", MailFolder.ARCHIVE -> "▣", MailFolder.TRASH -> "♲")
}
