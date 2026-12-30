package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.workbook.session.user.AllUserInfo
import it.evadid.homepage.control.info.WorkbookUserDataAnalyzer
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlDropdownMenu, SessionCredentialsEditor}
import org.scalajs.dom.HTMLInputElement

import org.scalajs.dom

case class DropdownMenuControl(fullInfo: FullInfo, curWorkbook: Option[AllWorkbookInfo], curUser: Option[AllUserInfo]) extends HtmlAppElement {

  private val isOpen: Var[Boolean] = Var(false)
  /** Rarely needed entries (session connections, full reset) are hidden unless the menu is opened with Shift. */
  private val showsHiddenOptions: Var[Boolean] = Var(false)
  private val credentialsOpen = Var(false)


  private val resetLabel: Signal[String] = fullInfo.signals.textSignal(WorkbookLabel.UserMenu("ResetAllData"))

  /** After confirmation, every answer of this workbook starts again from its default; the histories keep the rest. */
  private def resetAllData(): Unit = {
    val message = fullInfo.homepageInfoNow().languageMapStore.languageMaps
      .get(WorkbookLabel.UserMenu("ResetAllDataConfirm"))
      .flatMap(_.resolve(fullInfo.signals.languageSelection.now())).map(_.asString)
      .getOrElse("Set every answer in this workbook back to its default? Your earlier answers stay in the history.")
    if dom.window.confirm(message) then {
      fullInfo.interactions.resetAllToDefaults()
      closeMenu()
    }
  }

  private val currentUserInitials: Signal[String] = fullInfo.signals.user.map(_.map(_.user.initials).getOrElse("[?]"))

  private val logger = fullInfo.loggerSystemInfo.uiAndDomLogger


  private def closeMenu(): Unit = isOpen.set(false)

  private def downloadAll(): Unit = {
    WorkbookUserDataAnalyzer().downloadAllData(fullInfo)
  }


  private def switchUser(user: Option[AllUserInfo]): Unit = {
    fullInfo.userSessionControl.changeUser(user)
    closeMenu()
  }

  private def logout(): Unit = {
    switchUser(None)
  }


  private val userNameOrNobodySignal: Signal[String] =
    fullInfo.signals.user.map(_.map(_.user.name)).combineWith(fullInfo.signals.textSignal(WorkbookLabel.UserMenu("NoUserLoggedIn")))
      .map((name, nobody) => name.getOrElse(nobody))

  private val menu: HtmlDropdownMenu = HtmlDropdownMenu(isOpen,
    createDefaultMenu() ++ createSessionMenu() //++ createDemoMenu()
  )

  private def createDefaultMenu(): Seq[HtmlAppElement] = List(
    HtmlDropdownMenu.menuItem(fullInfo, "workbookSelection/backToCatalogue", _ => {
      fullInfo.workbookNavigationControl.changeWorkbook(None)
      closeMenu()
    })
  )


  private val uploadInput: ReactiveHtmlElement[HTMLInputElement] = laminarHelper(fullInfo).sessionFileUploadInput(logger, loadedFile => fullInfo.userSessionControl.tryContinueWithSessionFile(loadedFile))

  private def createSessionMenu(): Seq[HtmlAppElement] =
    List(
      HtmlDropdownMenu.menuLabel(userNameOrNobodySignal),
      HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("DownloadEverything"), _ => downloadAll())
    ) ++ Option.when(curUser.nonEmpty)(HtmlDropdownMenu.menuItem(resetLabel, _ => resetAllData(), showsHiddenOptions.signal)).toSeq ++ List(
      HtmlDropdownMenu.menuItem(fullInfo, "login/buttonLocalUpload", _ => uploadInput.ref.click())
    ) ++ Option.when(curUser.nonEmpty)(HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Account"), _ => {
      closeMenu()
      fullInfo.displayControl.showAccount(true)
    })).toSeq ++ Option.when(curUser.nonEmpty)(HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Settings"), _ => {
      closeMenu()
      fullInfo.displayControl.showSettings(true)
    })).toSeq ++ List(
      HtmlDropdownMenu.menuItem(Val("Session connections"), _ => {
        closeMenu();
        credentialsOpen.set(true)
      }, showsHiddenOptions.signal),
      HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Logout"), _ => logout())
    )



  /*private def createDemoMenu(): Seq[HtmlAppElement] = {
    List(
      HtmlDropdownMenu.menuLabel(fullInfo.signals.textSignal(WorkbookLabel.UserMenu("SwitchUser")))
    ) ++
      HomepageDefaults.selectableUsers.map(user => HtmlDropdownMenu.menuItem(Var(user.user.name).signal, _ => switchUser(Some(user))))
  }*/

  private val domElement: Element = div(
    cls := "workbook-user-menu",
    uploadInput,
    div(
      cls := "workbook-user-menu-button",
      typ := "button",
      aria.label := "Benutzermenü öffnen",
      title <-- currentUserInitials.map(name => s"Benutzermenü für $name öffnen"),
      onClick --> { event =>
        event.stopPropagation()
        showsHiddenOptions.set(event.shiftKey)
        isOpen.update(!_)
      },
      span(cls := "workbook-user-menu-icon", child.text <-- currentUserInitials),
      span(cls := "workbook-user-menu-caret", "▾")
    ),
    child.maybe <-- credentialsOpen.signal.map(open => Option.when(open)(SessionCredentialsEditor(fullInfo, () => credentialsOpen.set(false)).getDomElement())),
    child.maybe <-- isOpen.signal.map(open => Option.when(open)(menu.getDomElement()))
  )

  override def getDomElement(): Element = domElement
}
