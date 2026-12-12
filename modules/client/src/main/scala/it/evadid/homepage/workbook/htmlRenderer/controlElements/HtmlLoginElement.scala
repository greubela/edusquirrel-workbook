package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.user.User.SingleAccessToken
import it.evadid.core.datastructures.user.{AllUserInfo, User}
import it.evadid.distribution.commandTypes.UserCommands
import it.evadid.distribution.commandTypes.UserCommands.AuthMailRequest
import it.evadid.homepage.control.change.AuthenticationFailure
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement}
import it.evadid.util.logging.Logger
import org.scalajs.dom.HTMLInputElement

import scala.concurrent.{ExecutionContext, Future, Promise}

case class HtmlLoginElement(fullInfo: FullInfo) extends HtmlAppElement {

  private given ExecutionContext = ExecutionContext.global

  private val logger: Logger = fullInfo.loggerSystemInfo.uiAndDomLogger

  private val loginSucceededPromise: Promise[AllUserInfo] = Promise()

  // The last recognized user, also after an automatic login failed and its cached login was cleared.
  private val savedUser = fullInfo.userSessionControl.loginIdentity.now()
  private val identity = new LoginIdentityState(
    savedUser.map(_.name).getOrElse(""), savedUser.map(_.mail).getOrElse(""))
  private val nameVar = identity.name
  private val emailVar = identity.email

  def loginSucceededFuture: Future[AllUserInfo] = loginSucceededPromise.future

  def titleElement(id: String, level: Int): Element = {
    def normalizedLevel: Int = math.max(0, math.min(5, level))

    val heading = normalizedLevel match {
      case 0 => h1(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
      case 1 => h2(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
      case 2 => h3(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
      case 3 => h4(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
      case 4 => h5(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
      case _ => h6(text <-- fullInfo.signals.textSignal(LanguageMapContentId(id)))
    }
    div(
      cls := s"container-title container-title-level-${normalizedLevel} structure-element title-login",
      heading
    )
  }


  lazy val domElement: Element = {
    div(
      cls := "container-login",
      // An identity recognized after the page was built fills the fields unless the user has typed already.
      fullInfo.userSessionControl.loginIdentity.signal.changes.collect { case Some(user) => user } --> { user =>
        if nameVar.now().trim.isEmpty && emailVar.now().trim.isEmpty then {
          identity.changeName(user.name)
          identity.changeEmail(user.mail)
        }
      },
      div(
        cls := "container-login-section section-register",
        titleElement("login/titleLoginRegister", 1),
        div(
          cls := "container-login-body",
          div(
            cls := "login-area",
            titleElement("login/titleLoginStartOnline", 2),
            onlineStartBody
          ),
          div(
            cls := "login-area",
            titleElement("login/titleLoginStartLocal", 2),
            localStartBody
          ),
        )
      ),
      div(
        cls := "container-login-section section-continue",
        titleElement("login/titleLoginContinue", 1),
        div(
          cls := "container-login-body",
          div(
            cls := "login-area",
            titleElement("login/titleLoginContinueOnline", 2),
            onlineContinueBody
          ),
          div(
            cls := "login-area",
            titleElement("login/titleLoginContinueLocal", 2),
            localContinueBody
          ),
        )

      )
    )
  }


  private val onlineStartBody: Seq[Element] = {
    val action = new LoginActionState
    Seq[Element](
      ul(
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/onlineBenefit1"))),
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/onlineBenefit2"))),
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/onlineBenefit3"))),
      ),

      createTextInput(nameVar, "login/insertNamePlaceholder", identity.changeName),
      createEmailInput(emailVar, "login/enterMail"),
      actionButton("login/buttonRequestRegistration", action) {
        action.run(fullInfo.userSessionControl.tryOnlineRegistration(nameVar.now(), emailVar.now()),
          "login/statusRegistered", "login/errorRegistration")
      },
      actionStatus(action)
    )
  }

  // Start and Continue together (Insert Mail --> Insert Name or Token)

  private val localStartBody: Seq[Element] = {
    List(
      ul(
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/localBenefit1"))),
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/localBenefit2"))),
        li(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/localBenefit3"))),
      ),
      HtmlButtonElement.withTextLabel(fullInfo, LanguageMapContentId("login/buttonLocalLogin"), _ => fullInfo.userSessionControl.tryLocalRegistration(None, None)).getDomElement()
    )
  }

  private val localContinueBody: Seq[Element] = {

    val uploadInput: ReactiveHtmlElement[HTMLInputElement] = laminarHelper(fullInfo).sessionFileUploadInput(logger, loadedFile => fullInfo.userSessionControl.tryContinueWithSessionFile(loadedFile))

    List(
      uploadInput,
      HtmlButtonElement.withTextLabel(fullInfo, LanguageMapContentId("login/buttonLocalUpload"), _ => uploadInput.ref.click()).getDomElement()
    )
  }

  private def createFileInput(): Element = {
    input(
      label(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/uploadFile"))),
      typ := "file"
    )
  }

  private def createTextInput(underlyingVar: Var[String], labelId: String, updateValue: String => Unit): Element = {
    input(
      cls := "login-name-input",
      label(text <-- fullInfo.signals.textSignal(LanguageMapContentId(labelId))),
      placeholder <-- fullInfo.signals.textSignal(LanguageMapContentId(labelId)),
      typ := "text",
      controlled(
        value <-- underlyingVar.signal,
        onInput.mapToValue --> updateValue
      )
    )
  }


  private def createEmailInput(underlyingVar: Var[String], labelId: String): Element = {
    input(
      cls := "login-email-input",
      label(text <-- fullInfo.signals.textSignal(LanguageMapContentId(labelId))),
      placeholder <-- fullInfo.signals.textSignal(LanguageMapContentId(labelId)),
      required := true,
      typ := "email",
      controlled(
        value <-- underlyingVar.signal,
        onInput.mapToValue --> identity.changeEmail
      )
    )
  }


  private val onlineContinueBody: Seq[Element] = {

    val tokenVar = Var[String]("")
    val tokenInput = createTextInput(tokenVar, "login/insertTokenPlaceholder", tokenVar.set)

    val action = new LoginActionState

    def validatedEmail: String = {
      val email = emailVar.now().trim.toLowerCase
      if (!User.isEmail(email)) throw AuthenticationFailure("login/errorEmail")
      email
    }

    List(
      createEmailInput(emailVar, "login/enterMail"),
      actionButton("login/buttonRequestToken", action) {
        action.run(
          UserCommands.authMailCommand.sendCommandTo(fullInfo.backendExecutor,
            AuthMailRequest(validatedEmail), Some(logger)).flatMap { response =>
            if (response.result.sent) Future.successful(())
            else if (response.result.associatedUser.isEmpty) Future.failed(AuthenticationFailure("login/errorUnknownUser"))
            else Future.failed(AuthenticationFailure("login/errorTokenRequest"))
          }, "login/statusTokenSent", "login/errorTokenRequest")
      },
      tokenInput,
      actionButton("login/buttonRequestLogin", action) {
        action.run({
          val email = validatedEmail
          val token = tokenVar.now().trim
          if (token.isEmpty) Future.failed(AuthenticationFailure("login/errorTokenRequired"))
          else fullInfo.userSessionControl.tryLoginWith(email, SingleAccessToken(token))
        }, "login/statusLoggedIn", "login/errorLogin")
      },
      actionStatus(action)
    )
  }

  private def actionButton(labelId: String, state: LoginActionState)(action: => Future[Unit]): Element =
    HtmlButtonElement.withLabel(fullInfo.signals.textSignal(LanguageMapContentId(labelId)), _ => action,
      state.pending.signal.map(pending => ButtonState(loading = pending))).getDomElement()

  private def actionStatus(state: LoginActionState): Element =
    div(
      cls := "login-status",
      cls("login-status-error") <-- state.failed.signal,
      role := "status",
      child.text <-- state.messageKey.signal.flatMapSwitch { key =>
        if (key.isEmpty) Val("") else fullInfo.signals.textSignal(LanguageMapContentId(key))
      }
    )


  override def getDomElement(): Element = domElement
}
