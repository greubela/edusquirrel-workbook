package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlButtonElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.session.user.{AccountStatus, AllUserInfo, User}

import it.evadid.workbook.content.{DigitalWorkbookCatalog, WorkbookRegister}
import it.evadid.workbook.session.share.WorkbookShare

import java.time.Instant
import scala.util.{Failure, Success, Try}
import scala.concurrent.ExecutionContext

/** The user's account page, opened from the user menu ([[DropdownMenuControl]]): the account's status
  * ([[AccountStatus]]) and the step it offers next. An offline profile registers as an online account under its ID
  * and may synchronize to the server; a logged-out account logs in again and a registered one verifies its address,
  * both with a mailed code as on the login page ([[LoginFormControls.codeLogin]]); signed-in accounts change their
  * address, and verified ones ask to be confirmed as teachers. Laid out like the settings page ([[SettingsPage]]).
  */
final case class AccountPage(fullInfo: FullInfo) {
  private given ExecutionContext = ExecutionContext.global

  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private val controls = LoginFormControls(fullInfo)

  private def section(heading: Signal[String], hint: Option[Signal[String]], content: Modifier[HtmlElement]*): Element =
    sectionTag(cls := "settings-page__section", h3(child.text <-- heading),
      hint.map(note => p(cls := "settings-page__text", small(child.text <-- note))), div(cls := "settings-page__form", content))

  /** Name, mail address and status in one table; the status as a badge with its icon. */
  private def status(profile: Shown): Element = {
    def badge(tone: String, icon: UiIcon, label: LanguageMapContentId) =
      span(cls := s"status-badge $tone", icon.element, child.text <-- text(label))

    val statusBadge = profile.status match {
      case AccountStatus.Offline => badge("feedback-status--neutral", UiIcon.SyncOff, WorkbookLabel.Account("StatusOffline"))
      case AccountStatus.LoggedOut => badge("feedback-status--incorrect", UiIcon.AccountLoggedOut, WorkbookLabel.Account("StatusLoggedOut"))
      case AccountStatus.Registered => badge("feedback-status--partial", UiIcon.AccountRegistered, WorkbookLabel.Account("StatusRegistered"))
      case AccountStatus.Verified if profile.teacher =>
        badge("account-page__teacher-badge", UiIcon.AccountTeacher, WorkbookLabel.Account("TeacherVerified"))
      case AccountStatus.Verified => badge("feedback-status--correct", UiIcon.AccountVerified, WorkbookLabel.Account("StatusVerified"))
    }
    section(text(WorkbookLabel.Account("Status")), None,
      table(cls := "account-page__table",
        thead(tr(th(child.text <-- text(LanguageMapContentId("login/insertNamePlaceholder"))),
          th(child.text <-- text(LanguageMapContentId("login/enterMail"))), th(child.text <-- text(WorkbookLabel.Account("Status"))))),
        tbody(tr(td(profile.user.name), td(profile.user.mail),
          td(statusBadge)))))
  }

  private def goOnline: Element = {
    val identity = new LoginIdentityState("", "")
    val syncToServer = Var(true)
    val action = new LoginActionState
    section(text(WorkbookLabel.Account("GoOnline")), Some(text(WorkbookLabel.Account("GoOnlineHint"))),
      controls.textInput(identity.name, "login/insertNamePlaceholder", identity.changeName),
      controls.emailInput(identity.email, "login/enterMail", identity.changeEmail),
      label(cls := "settings-page__row",
        input(typ := "checkbox", cls := "simple-boolean-editor__checkbox",
          controlled(checked <-- syncToServer.signal, onInput.mapToChecked --> syncToServer.writer)),
        div(cls := "settings-page__text", span(child.text <-- text(WorkbookLabel.Account("SyncToServer"))), small(child.text <-- text(WorkbookLabel.Account("SyncToServerHint"))))),
      controls.actionButton(WorkbookLabel.Account("ButtonGoOnline").fullId, action) {
        action.run(fullInfo.userSessionControl.migrateToOnline(identity.name.now(), identity.email.now(), syncToServer.now()),
          WorkbookLabel.Account("StatusOnline").fullId, "login/errorRegistration")
      },
      controls.actionStatus(action))
  }

  /** The code login for `user`'s address under `heading` with `hint`, its last step labelled `buttonLabelId`. */
  private def codeLogin(user: User, heading: LanguageMapContentId, hint: LanguageMapContentId, buttonLabelId: String): Element = {
    val action = new LoginActionState
    section(text(heading), Some(text(hint)),
      controls.codeLogin(() => user.mail, action, buttonLabelId) :+ controls.actionStatus(action) *)
  }

  private def changeMail(user: User): Element = {
    val mail = Var(user.mail)
    val action = new LoginActionState
    section(text(WorkbookLabel.Account("ChangeMail")), Some(text(WorkbookLabel.Account("ChangeMailHint"))),
      controls.emailInput(mail, "login/enterMail", mail.set),
      controls.actionButton(WorkbookLabel.Account("ButtonChangeMail").fullId, action) {
        action.run(fullInfo.userSessionControl.changeMail(mail.now()), WorkbookLabel.Account("StatusMailChanged").fullId, "login/errorLogin")
      },
      controls.actionStatus(action))
  }

  private def teacherRequest: Element = {
    val description = Var("")
    val attachments = Var(Seq.empty[LoadedFile])
    val action = new LoginActionState
    val chooser = LaminarRenderHelper(fullInfo).fileUploadInput(fullInfo.loggerSystemInfo.uiAndDomLogger, "*/*", multiple = true,
      chosen => attachments.update(_ ++ chosen))

    section(text(WorkbookLabel.Account("Teacher")), Some(text(WorkbookLabel.Account("TeacherHint"))),
      p(cls := "settings-page__warning", role := "note", child.text <-- text(WorkbookLabel.Account("TeacherWarning"))),
      textArea(cls := "login-name-input", rows := 5, placeholder <-- text(WorkbookLabel.Account("TeacherDescription")), aria.label <-- text(WorkbookLabel.Account("TeacherDescription")),
        controlled(value <-- description.signal, onInput.mapToValue --> description.writer)),
      chooser,
      HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.Account("ButtonAttach"), _ => chooser.ref.click()).getDomElement(),
      ul(children <-- attachments.signal.map(_.map(file => li(file.description.filenameWithExtension)))),
      controls.actionButton(WorkbookLabel.Account("ButtonSendTeacherRequest").fullId, action) {
        action.run(fullInfo.userSessionControl.requestTeacherVerification(description.now(), attachments.now()), WorkbookLabel.Account("TeacherRequestSent").fullId, WorkbookLabel.Account("TeacherRequestFailed").fullId)
      },
      controls.actionStatus(action))
  }

  /** The workbook shares the account granted ([[it.evadid.workbook.session.share.WorkbookShare]]), loaded when the
    * section appears, each with a button that revokes it; granted from the user menu ([[WorkbookShareDialog]]).
    */
  private def shares: Element = {
    // None while loading.
    val listed = Var(Option.empty[Try[Seq[WorkbookShare]]])

    def reload(): Unit = fullInfo.workbookShares.list().onComplete(result => listed.set(Some(result)))

    def workbookTitle(share: WorkbookShare): Signal[String] = WorkbookRegister.idOf(share.workbookId).flatMap(DigitalWorkbookCatalog.entry)
      .fold(Val(share.workbookId.text))(entry => fullInfo.signals.textSignal(LanguageMapContentId(entry.titleKey)))

    def row(share: WorkbookShare): Element = tr(td(child.text <-- workbookTitle(share)), td(s"${share.teacher.name} (${share.teacher.mail})"),
      td(button(typ := "button", cls := "modal-dialog__close", UiIcon.Close.element,
        title <-- text(WorkbookLabel.Account("Revoke")), aria.label <-- text(WorkbookLabel.Account("Revoke")),
        onClick --> (_ => fullInfo.workbookShares.revoke(share).onComplete(_ => reload())))))

    section(text(WorkbookLabel.Account("Shares")), Some(text(WorkbookLabel.Account("SharesHint"))),
      onMountCallback(_ => reload()),
      child <-- listed.signal.map {
        case None => p(cls := "settings-page__text", child.text <-- text(LanguageMapContentId("login/statusPending")))
        case Some(Failure(_)) => p(cls := "settings-page__warning", role := "note", child.text <-- text(WorkbookLabel.Account("SharesFailed")))
        case Some(Success(Nil)) => p(cls := "settings-page__text", child.text <-- text(WorkbookLabel.Account("SharesNone")))
        case Some(Success(all)) => table(cls := "account-page__table",
          thead(tr(th(child.text <-- text(WorkbookLabel.Account("SharesWorkbook"))), th(child.text <-- text(WorkbookLabel.Account("SharesTeacher"))), th())),
          tbody(all.map(row)))
      })
  }

  /** What the page shows of a profile: its identity, status and whether it is a confirmed teacher, which the page shows
    * only for a verified mail address (docs/architecture/authentication.md).
    */
  private case class Shown(user: User, status: AccountStatus, teacher: Boolean)

  private def shown(info: AllUserInfo): Shown = {
    val now = Instant.now()
    Shown(info.user, AccountStatus.of(info, now), AccountStatus.isVerifiedTeacher(info, now))
  }

  /** The status and the steps it offers; rebuilt only when what is shown changes, so typed input stays. */
  private def sections(profile: Shown): Seq[Element] =
    status(profile) +: (profile.status match {
      case AccountStatus.Offline => Seq(goOnline)
      case AccountStatus.LoggedOut => Seq(codeLogin(profile.user, WorkbookLabel.Account("LogInAgain"), WorkbookLabel.Account("LogInAgainHint"), LoginFormControls.LoginLabelId))
      case AccountStatus.Registered => Seq(codeLogin(profile.user, WorkbookLabel.Account("Verify"), WorkbookLabel.Account("VerifyHint"), WorkbookLabel.Account("ButtonConfirmMail").fullId), changeMail(profile.user), shares)
      case AccountStatus.Verified => (changeMail(profile.user) +: Option.unless(profile.teacher)(teacherRequest).toSeq) :+ shares
    })

  def element: Element = div(cls := "settings-page",
    h2(cls := "settings-page__title", child.text <-- text(WorkbookLabel.UserMenu("Account"))),
    div(cls := "settings-page__sections", children <-- fullInfo.signals.user.map(_.map(shown)).distinct.map(_.toSeq.flatMap(sections))))
}
