package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.workbook.abstractions.WorkbookLabel
import it.evadid.workbook.content.{ClassOverviewAddress, SiteRoute, SiteTool}
import it.evadid.homepage.control.startup.SitePages

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.workbook.session.user.{AccountStatus, AllUserInfo}
import java.time.Instant
import it.evadid.homepage.control.info.WorkbookUserDataAnalyzer
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlDropdownMenu, SessionCredentialsEditor}
import org.scalajs.dom.HTMLInputElement

import org.scalajs.dom

/** The user menu: the navigation to the site's pages, the entries of the workbook the page shows (`curWorkbook`) and those
  * of the signed-in user (`curUser`). The navigation leaves out `page`, the page the menu is on.
  */
case class DropdownMenuControl(fullInfo: FullInfo, page: Option[SiteRoute], curWorkbook: Option[AllWorkbookInfo], curUser: Option[AllUserInfo])
    extends HtmlAppElement {

  private val isOpen: Var[Boolean] = Var(false)
  /** Rarely needed entries (session connections, full reset) are hidden unless the menu is opened with Shift. */
  private val showsHiddenOptions: Var[Boolean] = Var(false)
  private val credentialsOpen = Var(false)
  private val shareOpen = Var(false)

  /** Whether the user is a confirmed teacher, who has a class overview; the server reads a class's answers only for
    * one, so a teacher whose token expires meanwhile sees nothing new there.
    */
  private val teacher: Boolean = curUser.exists(AccountStatus.isVerifiedTeacher(_, Instant.now()))

  /** Whether the user holds a live login token, which sharing needs: an online account that is signed in. */
  private val signedIn: Boolean = curUser.exists(info => AccountStatus.of(info, Instant.now()) match {
    case AccountStatus.Registered | AccountStatus.Verified => true
    case AccountStatus.Offline | AccountStatus.LoggedOut => false
  })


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


  private val uploadInput: ReactiveHtmlElement[HTMLInputElement] = laminarHelper(fullInfo).sessionFileUploadInput(logger, loadedFile => fullInfo.userSessionControl.tryContinueWithSessionFile(loadedFile))

  /** The site's pages ([[SiteRoute.navigation]]) and, for a teacher, the class overview of the workbook shown: each leads
    * to its page.
    */
  private val navigationSection: Seq[HtmlAppElement] = {
    def link(label: Signal[String], href: String) = HtmlDropdownMenu.menuItem(label, _ => dom.window.location.assign(SitePages.url(href)))
    val pages = SiteRoute.navigation.filterNot((route, _) => page.contains(route)).map((route, title) => link(fullInfo.signals.textSignal(title), route.href))
    val classOverview = curWorkbook.filter(_ => teacher && !page.contains(SiteRoute.Tool(SiteTool.ClassOverview)))
      .flatMap(workbook => ClassOverviewAddress.href(workbook.loadedWorkbook.workbookId))
      .map(link(fullInfo.signals.textSignal(WorkbookLabel.UserMenu("ClassOverview")), _))
    HtmlDropdownMenu.menuLabel(fullInfo.signals.textSignal(WorkbookLabel.UserMenu("Navigation"))) +: (pages ++ classOverview)
  }

  /** The open workbook's entries under its title; without a workbook there is no such section. Downloading and resetting
    * need a user, uploading signs in as the file's user.
    */
  private def workbookSection(workbook: AllWorkbookInfo): Seq[HtmlAppElement] =
    Seq(HtmlDropdownMenu.menuLabel(fullInfo.signals.textSignal(workbook.loadedWorkbook.metadata.workbookTitle))) ++
      Option.when(curUser.nonEmpty)(HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("DownloadEverything"), _ => downloadAll())).toSeq ++
      Seq(HtmlDropdownMenu.menuItem(fullInfo, "login/buttonLocalUpload", _ => uploadInput.ref.click())) ++
      Option.when(signedIn)(HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("ShareWorkbook"), _ => {
        closeMenu()
        shareOpen.set(true)
      })).toSeq ++
      Option.when(curUser.nonEmpty)(HtmlDropdownMenu.menuItem(resetLabel, _ => resetAllData(), showsHiddenOptions.signal)).toSeq

  /** The signed-in user's entries under their name; without a user there is no such section. */
  private def userSection(user: AllUserInfo): Seq[HtmlAppElement] = Seq(
    HtmlDropdownMenu.menuLabel(Val(user.user.name)),
    HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Account"), _ => {
      closeMenu()
      fullInfo.displayControl.showAccount(true)
    }),
    HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Settings"), _ => {
      closeMenu()
      fullInfo.displayControl.showSettings(true)
    }),
    HtmlDropdownMenu.menuItem(Val("Session connections"), _ => {
      closeMenu()
      credentialsOpen.set(true)
    }, showsHiddenOptions.signal),
    HtmlDropdownMenu.menuItem(fullInfo, WorkbookLabel.UserMenu("Logout"), _ => logout()))

  private val entries: Seq[HtmlAppElement] = navigationSection ++ curWorkbook.toSeq.flatMap(workbookSection) ++ curUser.toSeq.flatMap(userSection)

  private val menu: HtmlDropdownMenu = HtmlDropdownMenu(isOpen, entries)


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
    child.maybe <-- shareOpen.signal.map(open => curWorkbook.filter(_ => open).map(workbook =>
      WorkbookShareDialog(fullInfo, workbook.loadedWorkbook.workbookId, () => shareOpen.set(false)).element)),
    child.maybe <-- credentialsOpen.signal.map(open => Option.when(open)(SessionCredentialsEditor(fullInfo, () => credentialsOpen.set(false)).getDomElement())),
    child.maybe <-- isOpen.signal.map(open => Option.when(open)(menu.getDomElement()))
  )

  override def getDomElement(): Element = domElement
}
