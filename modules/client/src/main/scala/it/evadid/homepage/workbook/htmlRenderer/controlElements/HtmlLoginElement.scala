package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.workbook.session.user.User
import it.evadid.homepage.control.change.AuthenticationFailure
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.HtmlButtonElement
import it.evadid.core.util.logging.Logger
import org.scalajs.dom.HTMLInputElement

import scala.concurrent.ExecutionContext

case class HtmlLoginElement(fullInfo: FullInfo) extends HtmlAppElement {

  private given ExecutionContext = ExecutionContext.global

  private val logger: Logger = fullInfo.loggerSystemInfo.uiAndDomLogger

  private val controls = LoginFormControls(fullInfo)

  // The last recognized user, also after an automatic login failed and its cached login was cleared.
  private val savedUser = fullInfo.userSessionControl.loginIdentity.now()
  private val identity = new LoginIdentityState(
    savedUser.map(_.name).getOrElse(""), savedUser.map(_.mail).getOrElse(""))
  private val nameVar = identity.name
  private val emailVar = identity.email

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

      controls.textInput(nameVar, "login/insertNamePlaceholder", identity.changeName),
      controls.emailInput(emailVar, "login/enterMail", identity.changeEmail),
      controls.actionButton("login/buttonRequestRegistration", action) {
        action.run(fullInfo.userSessionControl.tryOnlineRegistration(nameVar.now(), emailVar.now()),
          "login/statusRegistered", "login/errorRegistration")
      },
      controls.actionStatus(action)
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

  private val onlineContinueBody: Seq[Element] = {
    val action = new LoginActionState

    def validatedEmail(): String = {
      val email = emailVar.now().trim.toLowerCase
      if (!User.isEmail(email)) throw AuthenticationFailure("login/errorEmail")
      email
    }

    (controls.emailInput(emailVar, "login/enterMail", identity.changeEmail) +: controls.codeLogin(validatedEmail, action)) :+
      controls.actionStatus(action)
  }

  override def getDomElement(): Element = domElement
}
