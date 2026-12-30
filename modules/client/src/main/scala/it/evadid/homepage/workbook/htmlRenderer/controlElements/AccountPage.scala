package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.change.AuthenticationFailure
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.session.user.{AccountStatus, AllUserInfo, User, UserCommands}
import it.evadid.workbook.session.user.UserCommands.TeacherVerificationRequest

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}

/** The user's account page, opened from the user menu ([[DropdownMenuControl]]): the account's status
  * ([[AccountStatus]]) and the step it offers next. An offline profile registers as an online account under its ID
  * and may synchronize to the server; a logged-out account logs in again and a registered one verifies its address,
  * both with a mailed code as on the login page ([[LoginFormControls.codeLogin]]); signed-in accounts change their
  * address, and verified ones ask to be confirmed as teachers. Laid out like the settings page ([[SettingsPage]]).
  */
final case class AccountPage(fullInfo: FullInfo) {
  private given ExecutionContext = ExecutionContext.global

  private def text(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private def account(key: String): Signal[String] = text(WorkbookLabel.Account(key))

  /** A message key of the account labels, as [[LoginActionState]] shows it. */
  private def messageKey(key: String): String = WorkbookLabel.Account(key).fullId

  private val controls = LoginFormControls(fullInfo)

  private def section(heading: Signal[String], hint: Option[Signal[String]], content: Modifier[HtmlElement]*): Element =
    sectionTag(cls := "settings-page__section", h3(child.text <-- heading),
      hint.map(note => p(cls := "settings-page__text", small(child.text <-- note))), div(cls := "settings-page__form", content))

  private def status(profile: Shown): Element =
    section(account("Status"), None,
      div(cls := "settings-page__row", div(cls := "settings-page__text",
        span(s"${profile.user.name} · ${profile.user.mail}"),
        small(child.text <-- account(s"Status${profile.status}")),
        Option.when(profile.teacher)(small(child.text <-- account("TeacherVerified"))))))

  private def goOnline: Element = {
    val identity = new LoginIdentityState("", "")
    val syncToServer = Var(true)
    val action = new LoginActionState
    section(account("GoOnline"), Some(account("GoOnlineHint")),
      controls.textInput(identity.name, "login/insertNamePlaceholder", identity.changeName),
      controls.emailInput(identity.email, "login/enterMail", identity.changeEmail),
      label(cls := "settings-page__row",
        input(typ := "checkbox", cls := "simple-boolean-editor__checkbox",
          controlled(checked <-- syncToServer.signal, onInput.mapToChecked --> syncToServer.writer)),
        div(cls := "settings-page__text", span(child.text <-- account("SyncToServer")), small(child.text <-- account("SyncToServerHint")))),
      controls.actionButton(messageKey("ButtonGoOnline"), action) {
        action.run(fullInfo.userSessionControl.migrateToOnline(identity.name.now(), identity.email.now(), syncToServer.now()),
          messageKey("StatusOnline"), "login/errorRegistration")
      },
      controls.actionStatus(action))
  }

  private def codeLogin(user: User, heading: String): Element = {
    val action = new LoginActionState
    section(account(heading), Some(account(s"${heading}Hint")), controls.codeLogin(() => user.mail, action) :+ controls.actionStatus(action) *)
  }

  private def changeMail(user: User): Element = {
    val mail = Var(user.mail)
    val action = new LoginActionState
    section(account("ChangeMail"), Some(account("ChangeMailHint")),
      controls.emailInput(mail, "login/enterMail", mail.set),
      controls.actionButton(messageKey("ButtonChangeMail"), action) {
        action.run(fullInfo.userSessionControl.changeMail(mail.now()), messageKey("StatusMailChanged"), "login/errorLogin")
      },
      controls.actionStatus(action))
  }

  private def teacherRequest: Element = {
    val description = Var("")
    val attachments = Var(Seq.empty[LoadedFile])
    val action = new LoginActionState
    val chooser = LaminarRenderHelper(fullInfo).fileUploadInput(fullInfo.loggerSystemInfo.uiAndDomLogger, "*/*", multiple = true,
      chosen => attachments.update(_ ++ chosen))

    def send(): Future[Unit] =
      if description.now().trim.isEmpty then Future.failed(AuthenticationFailure(messageKey("TeacherDescriptionRequired")))
      else UserCommands.teacherVerificationCommand.sendCommandTo(
        fullInfo.defaults.backendExecutorWithCredentials(fullInfo.current.userInfo.flatMap(_.credentials.signedBackendToken)),
        TeacherVerificationRequest(description.now().trim, attachments.now().toList)).flatMap(response =>
        if response.result.sent then Future.unit else Future.failed(AuthenticationFailure(messageKey("TeacherRequestFailed"))))

    section(account("Teacher"), Some(account("TeacherHint")),
      p(cls := "settings-page__warning", role := "note", child.text <-- account("TeacherWarning")),
      textArea(cls := "login-name-input", rows := 5, placeholder <-- account("TeacherDescription"), aria.label <-- account("TeacherDescription"),
        controlled(value <-- description.signal, onInput.mapToValue --> description.writer)),
      chooser,
      HtmlButtonElement.withTextLabel(fullInfo, WorkbookLabel.Account("ButtonAttach"), _ => chooser.ref.click()).getDomElement(),
      ul(children <-- attachments.signal.map(_.map(file => li(file.description.filenameWithExtension)))),
      controls.actionButton(messageKey("ButtonSendTeacherRequest"), action) {
        action.run(send(), messageKey("TeacherRequestSent"), messageKey("TeacherRequestFailed"))
      },
      controls.actionStatus(action))
  }

  /** What the page shows of a profile: its identity, status and whether it is a confirmed teacher. */
  private case class Shown(user: User, status: AccountStatus, teacher: Boolean)

  private def shown(info: AllUserInfo): Shown = {
    val now = Instant.now()
    Shown(info.user, AccountStatus.of(info, now), AccountStatus.isVerifiedTeacher(info, now))
  }

  /** The status and the steps it offers; rebuilt only when what is shown changes, so typed input stays. */
  private def sections(profile: Shown): Seq[Element] =
    status(profile) +: (profile.status match {
      case AccountStatus.Offline => Seq(goOnline)
      case AccountStatus.LoggedOut => Seq(codeLogin(profile.user, "LogInAgain"))
      case AccountStatus.Registered => Seq(codeLogin(profile.user, "Verify"), changeMail(profile.user))
      case AccountStatus.Verified => changeMail(profile.user) +: Option.unless(profile.teacher)(teacherRequest).toSeq
    })

  def element: Element = div(cls := "settings-page",
    h2(cls := "settings-page__title", child.text <-- text(WorkbookLabel.UserMenu("Account"))),
    div(cls := "settings-page__sections", children <-- fullInfo.signals.user.map(_.map(shown)).distinct.map(_.toSeq.flatMap(sections))))
}
