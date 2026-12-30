package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}

import it.evadid.workbook.session.WorkbookPageView
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import org.scalajs.dom
import org.scalajs.dom.HTMLDivElement

case class HtmlWorkbookDomElement(fullInfo: FullInfo) extends HtmlAppElement {

  override def getDomElement(): Element = workbookDomElement

  private lazy val domElement: ReactiveHtmlElement[HTMLDivElement] = workbookDomElement

  private lazy val workbookDomElement: ReactiveHtmlElement[HTMLDivElement] = {
    div(
      EventStream.periodic(120000).map(_ => fullInfo.interactions.sync.ensureSynced()) --> Observer.empty,
      // A newly selected section is read from its top, however far the previous one was scrolled.
      fullInfo.signals.activeSection.distinct.changes --> { _ => dom.window.scrollTo(0, 0) },
      cls := "workbook-app-shell",
      dialogElement,
      settingsDialog,
      accountDialog,
      mainTag(
        cls := "workbook-main", div(
          cls := "it/evadid/homepage/workbook",
          children <-- workbookBodyDomSignal.map(createDomElement)
        )
      )
    )
  }
  // BODY

  /** What the page shows ([[WorkbookPageView.of]]); a new view only when it changes, or its workbook is loaded anew. */
  private lazy val pageView: Signal[WorkbookPageView] = {
    // The view depends only on who is signed in: a changed setting of theirs (e.g. Eva's) must not rebuild the body.
    val userSignal = fullInfo.signals.user.map(_.map(_.user)).distinct
    fullInfo.signals.workbook.combineWith(userSignal, fullInfo.userSessionControl.autoLoginPending)
      .map(WorkbookPageView.of)
      .distinctByFn((previous, next) =>
        previous == next && previous.shownWorkbook.zip(next.shownWorkbook).forall((a, b) => a.loadedWorkbook eq b.loadedWorkbook))
  }

  private lazy val workbookBodyDomSignal: Signal[Element] =
    // Construct the registry before any view asks for an interaction's reporters.
    pageView.combineWith(fullInfo.reporters.all).map((view, _) => view match {
      case WorkbookPageView.Catalogue => HtmlSelectWorkbookElement(fullInfo).getDomElement()
      case WorkbookPageView.SigningIn(_) => signingInStatus
      case WorkbookPageView.Login(_) => HtmlLoginElement(fullInfo).getDomElement()
      case WorkbookPageView.Working(workbookInfo, _) => HtmlWorkbookBodyElement(fullInfo, workbookInfo).getDomElement()
    })

  private def signingInStatus: Element = div(
    cls := "container-login",
    div(cls := "login-status", role := "status", text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/statusPending"))))

  // HEADER AND FOOTER

  lazy val privacyFooterStringSignal: Signal[String] = {

    fullInfo.signals.user.flatMapSwitch(allUserInfoOp => {
      if (allUserInfoOp.isEmpty) fullInfo.signals.textSignal(LanguageMapContentId("login/privacyFooterNoLogin"))
      else if (!allUserInfoOp.get.config.isOnlineAccount) fullInfo.signals.textSignal(LanguageMapContentId("login/privacyFooterLocalLogin"))
      else {
        val syncDest = allUserInfoOp.get.config.syncDestinations.map(_.syncDestination)


        fullInfo.signals.textSignal(
          LanguageMapContentId("login/privacyFooterOnlineLogin"),
          List(syncDest.size.toString, syncDest.count(!_.isRemote).toString, syncDest.count(_.isRemote).toString))
      }
    })

  }

  /** The privacy notice can be closed with its cross; it shows again after a page reload. It is hidden while signing in. */
  private lazy val privacyFooterClosed: Var[Boolean] = Var(false)

  private def createDomElement(bodyDom: Element): Seq[Element] = List(
    div(
      cls := "workbook-header",
      children <-- headerChildren
    ),
    bodyDom,
    footerTag(
      cls := "workbook-footer",
      // While signing in, the notice for nobody signed in would be wrong a moment later.
      display <-- privacyFooterClosed.signal.combineWith(pageView).map((closed, view) =>
        if closed || view.isInstanceOf[WorkbookPageView.SigningIn] then "none" else ""),
      div(
        cls := "workbook-footer-content",
        span(text <-- privacyFooterStringSignal),
        button(
          typ := "button",
          cls := "workbook-footer-close",
          aria.label <-- fullInfo.signals.textSignal(LanguageMapContentId("login/privacyFooterClose")),
          title <-- fullInfo.signals.textSignal(LanguageMapContentId("login/privacyFooterClose")),
          "×",
          onClick --> { _ => privacyFooterClosed.set(true) }
        )
      )
    )
  )


  /** The title and the user menu; in a workbook the section path below ([[SectionPath]]), outside one the flags, which a
    * workbook shows in its rail ([[WorkbookJumpRail]]). While the automatic login runs, the workbook's title alone.
    */
  lazy val headerChildren: Signal[Seq[Element]] =
    pageView.combineWith(fullInfo.signals.user).map((view, user) => view match {
      case WorkbookPageView.Catalogue =>
        List(titleLine(LanguageMapContentId("workbookSelection/title")), DropdownMenuControl(fullInfo, None, user).getDomElement(),
          LanguageSelectionLine(fullInfo).getDomElement())
      case WorkbookPageView.SigningIn(workbookInfo) => List(titleLine(workbookInfo.loadedWorkbook.metadata.workbookTitle))
      case WorkbookPageView.Login(workbookInfo) =>
        List(titleLine(LanguageMapContentId("login/titleLoginPage")), DropdownMenuControl(fullInfo, Some(workbookInfo), user).getDomElement(),
          LanguageSelectionLine(fullInfo).getDomElement())
      case WorkbookPageView.Working(workbookInfo, _) =>
        List(titleLine(workbookInfo.loadedWorkbook.metadata.workbookTitle), DropdownMenuControl(fullInfo, Some(workbookInfo), user).getDomElement())
          ++ SectionPath(fullInfo, workbookInfo.loadedWorkbook).element.toList
    })

  private def titleLine(title: LanguageMapContentId): Element =
    div(cls := "workbook-title-line", h1(text <-- fullInfo.signals.textSignal(title)))

  // FULLSCREEN STUFF


  private lazy val fullscreenActiveElementSignal: Signal[Option[HtmlAppElement]] = fullInfo.signals.display.map(_.fullscreenElement).distinct

  /** The fullscreen element in a modal dialog, mounted only while one is shown. Escape and the close button close it;
    * a click beside it only where the element allows ([[HtmlAppElement.dismissOnOutsideClick]]).
    */
  private lazy val dialogElement: Modifier[HtmlElement] = child.maybe <-- fullscreenActiveElementSignal.map(_.map(element =>
    fullscreenDialog(element.getDomElement(), () => fullInfo.displayControl.closeFullscreen(), element.dismissOnOutsideClick)))

  /** The user's settings page ([[SettingsPage]]) in the same kind of dialog, above a fullscreen element. */
  private lazy val settingsDialog: Modifier[HtmlElement] =
    userPageDialog(_.settingsShown, SettingsPage(fullInfo).element, fullInfo.displayControl.showSettings(false))

  /** The user's account page ([[AccountPage]]), like the settings page. */
  private lazy val accountDialog: Modifier[HtmlElement] =
    userPageDialog(_.accountShown, AccountPage(fullInfo).element, fullInfo.displayControl.showAccount(false))

  private def userPageDialog(shown: AllDisplayInfo => Boolean, page: => Element, close: => Unit): Modifier[HtmlElement] =
    child.maybe <-- fullInfo.signals.display.map(shown).distinct.map(open => Option.when(open)(fullscreenDialog(page, () => close)))

  private def fullscreenDialog(content: Element, close: () => Unit, dismissOnOutsideClick: Boolean = false): Element =
    dialogTag(
      cls := "fullscreen-overlay-dialog",
      ModalDialog.whileMounted(close, dismissOnOutsideClick),
      div(cls("fullscreen-content-container"), content),
      button(
        typ := "button",
        cls := "fullscreen-close-button",
        aria.label := "Exit full screen",
        title := "Exit full screen",
        UiIcon.Close.element,
        onClick --> (_ => close())
      )
    )

}
