package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.WorkbookPageView
import it.evadid.homepage.webElements.basic.{FullscreenDialog, ModalDialog, UiIcon}
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.content.SiteRoute
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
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
      UserPageDialogs(fullInfo),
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


  /** The title, in a workbook with its authors, and the user menu; in a workbook the section path below ([[SectionPath]]),
    * outside one the flags, which a workbook shows in its rail ([[WorkbookJumpRail]]). While the automatic login runs, the
    * workbook's title and authors alone.
    */
  lazy val headerChildren: Signal[Seq[Element]] =
    pageView.combineWith(fullInfo.signals.user).map((view, user) => view match {
      case WorkbookPageView.Catalogue =>
        List(titleLine(SiteRoute.CatalogueTitle), DropdownMenuControl(fullInfo, Some(SiteRoute.Catalogue), None, user).getDomElement(),
          LanguageSelectionLine(fullInfo).getDomElement())
      case WorkbookPageView.SigningIn(workbookInfo) => List(workbookTitleLine(workbookInfo.loadedWorkbook.metadata))
      case WorkbookPageView.Login(workbookInfo) =>
        List(titleLine(LanguageMapContentId("login/titleLoginPage")), DropdownMenuControl(fullInfo, None, Some(workbookInfo), user).getDomElement(),
          LanguageSelectionLine(fullInfo).getDomElement())
      case WorkbookPageView.Working(workbookInfo, _) =>
        List(workbookTitleLine(workbookInfo.loadedWorkbook.metadata), DropdownMenuControl(fullInfo, None, Some(workbookInfo), user).getDomElement())
          ++ SectionPath(fullInfo, workbookInfo.loadedWorkbook).element.toList
    })

  private def titleLine(title: LanguageMapContentId, below: Option[Element] = None): Element =
    div(cls := "workbook-title-line", h1(text <-- fullInfo.signals.textSignal(title)), below)

  /** A workbook's title with its authors below. */
  private def workbookTitleLine(metadata: WorkbookMetadata): Element =
    titleLine(metadata.workbookTitle, Option(metadata.authorNames).filter(_.nonEmpty).map(p(cls := "workbook-title-line__author", _)))

  // FULLSCREEN STUFF


  /** The fullscreen element ([[FullscreenDialog.ofPage]]). */
  private lazy val dialogElement: Modifier[HtmlElement] = FullscreenDialog.ofPage(fullInfo)

}
