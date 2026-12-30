package it.evadid.homepage.workbook.htmlRenderer.controlElements

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.change.AuthenticationFailure
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.workbook.session.user.User.SingleAccessToken
import it.evadid.workbook.session.user.UserCommands
import it.evadid.workbook.session.user.UserCommands.AuthMailRequest

import scala.concurrent.{ExecutionContext, Future}

/** The inputs, buttons and status line of the login page ([[HtmlLoginElement]]) and the account page ([[AccountPage]]),
  * labelled from the `login` language map.
  */
private[controlElements] final class LoginFormControls(fullInfo: FullInfo)(using ExecutionContext) {
  private def label(id: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(id))

  def textInput(underlying: Var[String], labelId: String, update: String => Unit): Element =
    input(cls := "login-name-input", placeholder <-- label(labelId), aria.label <-- label(labelId), typ := "text",
      controlled(value <-- underlying.signal, onInput.mapToValue --> update))

  def emailInput(underlying: Var[String], labelId: String, update: String => Unit): Element =
    input(cls := "login-email-input", placeholder <-- label(labelId), aria.label <-- label(labelId), required := true,
      typ := "email", controlled(value <-- underlying.signal, onInput.mapToValue --> update))

  def actionButton(labelId: String, state: LoginActionState)(action: => Future[Unit]): Element =
    HtmlButtonElement.withLabel(label(labelId), _ => action, state.pending.signal.map(pending => ButtonState(loading = pending))).getDomElement()

  def actionStatus(state: LoginActionState): Element =
    div(cls := "login-status", cls("login-status-error") <-- state.failed.signal, role := "status",
      child.text <-- state.messageKey.signal.flatMapSwitch(key => if key.isEmpty then Val("") else label(key)))

  /** Requesting a login code for the address `mail` names (failing with the message to show) and logging in with it
    * by the button labelled `loginLabelId`, which continues as every login does
    * ([[it.evadid.homepage.control.change.UserSessionControl.tryLoginWith]]).
    */
  def codeLogin(mail: () => String, action: LoginActionState, loginLabelId: String): Seq[Element] = {
    val code = Var("")
    Seq(
      actionButton("login/buttonRequestToken", action) {
        action.run(UserCommands.authMailCommand.sendCommandTo(fullInfo.backendExecutor, AuthMailRequest(mail()),
          Some(fullInfo.loggerSystemInfo.uiAndDomLogger)).flatMap { response =>
          if response.result.sent then Future.unit
          else if response.result.associatedUser.isEmpty then Future.failed(AuthenticationFailure("login/errorUnknownUser"))
          else Future.failed(AuthenticationFailure("login/errorTokenRequest"))
        }, "login/statusTokenSent", "login/errorTokenRequest")
      },
      textInput(code, "login/insertTokenPlaceholder", code.set),
      actionButton(loginLabelId, action) {
        action.run({
          val address = mail()
          val entered = code.now().trim
          if entered.isEmpty then Future.failed(AuthenticationFailure("login/errorTokenRequired"))
          else fullInfo.userSessionControl.tryLoginWith(address, SingleAccessToken(entered))
        }, "login/statusLoggedIn", "login/errorLogin")
      })
  }
}

private[controlElements] object LoginFormControls {
  /** The label of the code login's last step where it logs in. */
  val LoginLabelId = "login/buttonRequestLogin"
}
