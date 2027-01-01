package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.BooleanAsAttrPresenceCodec
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.mailbox.MailboxEditor.Label
import it.evadid.workbook.interactions.mailbox.{Mailbox, MailFolder}

/** The folders and the message list of a mailbox, side by side in [[MailboxEditor]] and small in [[preview]]. They show
  * the folder `shown` of `mailbox` and report what the learner chooses.
  */
object MailboxLists {
  private val icons: Map[MailFolder, String] = Map(MailFolder.INBOX -> "📥", MailFolder.SENT -> "📤", MailFolder.MARKED -> "★",
    MailFolder.ARCHIVE -> "▣", MailFolder.TRASH -> "♲")

  private def labelText(fullInfo: FullInfo, label: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(label)

  /** The folders with the number of their messages; choosing one passes it to `select`. */
  def folders(fullInfo: FullInfo, mailbox: Signal[Mailbox], shown: Signal[MailFolder], select: MailFolder => Unit): Element =
    navTag(cls := "mail-folders", aria.label <-- labelText(fullInfo, Label.Folders),
      MailFolder.values.toSeq.map(f => button(typ := "button",
        cls("is-selected") <-- shown.map(_ == f), aria.pressed <-- shown.map(v => (v == f).toString),
        span(icons(f)), span(text <-- labelText(fullInfo, f.label)),
        span(cls := "mail-count", text <-- mailbox.map(_.mailsIn(f).size.toString)),
        onClick --> (_ => select(f)))))

  /** The messages of the folder `shown`: unread ones with a dot, those in `misplaced` marked as wrong, the one in
    * `selected` highlighted; choosing one passes its id to `select`.
    */
  def mails(fullInfo: FullInfo, mailbox: Signal[Mailbox], shown: Signal[MailFolder], misplaced: Signal[Set[String]],
      selected: Signal[Option[String]], select: String => Unit): Element = div(cls := "mail-list", role := "list",
    children <-- mailbox.combineWith(shown, selected, misplaced).map { (current, folder, chosen, wrong) =>
      val mails = current.mailsIn(folder)
      if (mails.isEmpty) List(p(text <-- labelText(fullInfo, Label.EmptyFolder))) else mails.map(m => button(
        typ := "button", cls := "mail-list-item", cls("is-unread") := !current.isRead(m),
        cls("answer-part--wrong") := wrong(m.id),
        cls("is-selected") := chosen.contains(m.id), aria.pressed := chosen.contains(m.id).toString,
        span(cls := "mail-sender", (if (current.isRead(m)) "" else "● "), child.text <-- MailViewer.texts(fullInfo, m).map(_.senderName)),
        span(cls := "mail-subject", child.text <-- MailViewer.texts(fullInfo, m).map(_.subject)), timeTag(m.timestamp), onClick --> (_ => select(m.id))))
    })

  /** The mailbox small and not operable, in the folder the editor opens in ([[Mailbox.openingFolder]]). `inert` also
    * hides the lists from screen readers, so the preview is a picture named by the folders and their counts.
    */
  def preview(fullInfo: FullInfo, mailbox: Signal[Mailbox], misplaced: Signal[Set[String]]): Element = {
    val shown = mailbox.map(_.openingFolder).distinct
    val folderCounts = mailbox.combineWith(Signal.combineSeq(MailFolder.values.toSeq.map(f => labelText(fullInfo, f.label).map(f -> _))))
      .map((current, labels) => labels.map((f, label) => s"$label ${current.mailsIn(f).size}").mkString(", "))
    div(cls := "mail-simulator mail-preview", role := "img",
      aria.label <-- labelText(fullInfo, Label.Folders).combineWith(folderCounts).map((title, counts) => s"$title: $counts"),
      div(cls := "mail-workspace", htmlAttr("inert", BooleanAsAttrPresenceCodec) := true, folders(fullInfo, mailbox, shown, _ => ()),
        mails(fullInfo, mailbox, shown, misplaced, Val(None), _ => ())))
  }
}
