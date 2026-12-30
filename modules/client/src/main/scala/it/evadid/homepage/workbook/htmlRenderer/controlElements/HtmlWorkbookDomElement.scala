package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.model.{AllDisplayInfo, FullInfo}

import it.evadid.workbook.session.AllWorkbookInfo
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.AllUserInfo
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

  private lazy val workbookBodyDomSignal: Signal[Element] = {
    val workbookSignal = fullInfo.signals.workbook.distinctByFn((previous, next) =>
      previous == next && previous.zip(next).forall((a, b) => a.loadedWorkbook eq b.loadedWorkbook))
    // The body depends only on who is signed in: a changed setting of theirs (e.g. Eva's) must not rebuild it.
    val userSignal = fullInfo.signals.user.map(_.map(_.user)).distinct
    // Construct the registry before any view asks for an interaction's reporters.
    val watchSignal = workbookSignal.combineWith(userSignal, fullInfo.reporters.all)

    watchSignal.map {
      case (None, _, _) => HtmlSelectWorkbookElement(fullInfo).getDomElement()
      case (_, None, _) => HtmlLoginElement(fullInfo).getDomElement()
      case (Some(workbookInfo), Some(_), _) => HtmlWorkbookBodyElement(fullInfo, workbookInfo).getDomElement()
    }
  }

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

  /** The privacy notice can be closed with its cross; it shows again after a page reload. */
  private lazy val privacyFooterClosed: Var[Boolean] = Var(false)

  private def createDomElement(bodyDom: Element): Seq[Element] = List(
    div(
      cls := "workbook-header",
      children <-- headerChildren
    ),
    bodyDom,
    footerTag(
      cls := "workbook-footer",
      display <-- privacyFooterClosed.signal.map(closed => if closed then "none" else ""),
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
    * workbook shows in its rail ([[WorkbookJumpRail]]).
    */
  lazy val headerChildren: Signal[Seq[Element]] = {
    fullInfo.signals.workbook.combineWith(fullInfo.signals.user).map(
      (workbook, user) => {
        val below = (workbook, user) match {
          case (Some(workbookInfo), Some(_)) => SectionPath(fullInfo, workbookInfo.loadedWorkbook).element.toList
          case _ => List(LanguageSelectionLine(fullInfo).getDomElement())
        }
        List(createTitleLine(workbook, user), DropdownMenuControl(fullInfo, workbook, user).getDomElement()) ++ below
      })
  }

  private def createTitleLine(workbook: Option[AllWorkbookInfo], user: Option[AllUserInfo]): Element = {
    if (workbook.isEmpty) {
      div(
        cls := "workbook-title-line",
        h1(text <-- fullInfo.signals.textSignal(LanguageMapContentId("workbookSelection/title"))),
      )
    }
    else if (user.isEmpty)
      div(
        cls := "workbook-title-line",
        h1(text <-- fullInfo.signals.textSignal(LanguageMapContentId("login/titleLoginPage"))),
      )
    else {
      div(
        cls := "workbook-title-line",
        h1(text <-- fullInfo.signals.textSignal(workbook.get.loadedWorkbook.metadata.workbookTitle)),
      )
    }
  }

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
