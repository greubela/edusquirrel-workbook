package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.homepage.control.model.FullInfo

import it.evadid.workbook.session.AllWorkbookInfo
import it.evadid.homepage.webElements.basic.PageScrollLock
import com.raquo.laminar.api.L.*
import com.raquo.laminar.keys.EventProp
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.user.AllUserInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.abstractions.TypeOfTextDisplay.PLAINTEXT_UNDERSCORE_REPLACABLE
import org.scalajs.dom
import org.scalajs.dom.HTMLDivElement

case class HtmlWorkbookDomElement(fullInfo: FullInfo) extends HtmlAppElement {

  override def getDomElement(): Element = workbookDomElement

  private lazy val domElement: ReactiveHtmlElement[HTMLDivElement] = workbookDomElement

  private lazy val workbookDomElement: ReactiveHtmlElement[HTMLDivElement] = {
    div(
      EventStream.periodic(10000).map(_ => fullInfo.interactions.sync.ensureSynced()) --> Observer.empty,
      // A newly selected section is read from its top, however far the previous one was scrolled.
      fullInfo.signals.activeSection.distinct.changes --> { _ => dom.window.scrollTo(0, 0) },
      cls := "workbook-app-shell",
      dialogElement,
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
    val userSignal = fullInfo.signals.user.distinct
    // Construct the registry before any view asks for an interaction's reporters.
    val watchSignal = workbookSignal.combineWith(userSignal, fullInfo.reporters.all)

    watchSignal.map {
      case (None, _, _) => HtmlSelectWorkbookElement(fullInfo).getDomElement()
      case (_, None, _) => HtmlLoginElement(fullInfo).getDomElement()
      case (Some(workbookInfo), Some(userInfo), _) => HtmlWorkbookBodyElement(fullInfo, workbookInfo, userInfo).getDomElement()
    }
  }

  // HEADER AND FOOTER

  private def collapsedSignal: Signal[Boolean] = fullInfo.signals.display.map(_.collapsedNavigation)


  lazy val privacyFooterStringSignal: Signal[String] = {

    fullInfo.signals.user.flatMapSwitch(allUserInfoOp => {
      if (allUserInfoOp.isEmpty) laminarHelper(fullInfo).plaintextStringSignal("login/privacyFooterNoLogin")
      else if (!allUserInfoOp.get.config.isOnlineAccount) {
        val syncDest = allUserInfoOp.get.config.syncDestinations.map(_.syncDestination)
        laminarHelper(fullInfo).contentIdStringSignal(
          "login/privacyFooterLocalLogin",
          PLAINTEXT_UNDERSCORE_REPLACABLE,
          List(syncDest.mkString("(", ", ", ")"))
        )
      }
      else {
        val syncDest = allUserInfoOp.get.config.syncDestinations.map(_.syncDestination)


        laminarHelper(fullInfo).contentIdStringSignal(
          LanguageMapContentId("login/privacyFooterOnlineLogin"),
          PLAINTEXT_UNDERSCORE_REPLACABLE,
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
          aria.label <-- laminarHelper(fullInfo).plaintextStringSignal("login/privacyFooterClose"),
          title <-- laminarHelper(fullInfo).plaintextStringSignal("login/privacyFooterClose"),
          "×",
          onClick --> { _ => privacyFooterClosed.set(true) }
        )
      )
    )
  )


  lazy val headerChildren: Signal[Seq[Element]] = {
    fullInfo.signals.workbook.combineWith(fullInfo.signals.user, collapsedSignal).map(
      (workbook, user, collapsed) => {
        // Collapsed, only the toggle remains, so the workbook gets the whole screen.
        if (collapsed) List(createDomToggleButton())
        else {
          val section: Seq[Element] = if (workbook.isEmpty || user.isEmpty) List() else List(SectionSelectionLine(fullInfo, workbook.get).getDomElement())
          val programming = workbook.map(_.loadedWorkbook.metadata.languages.availableProgrammingLanguages).filter(_.nonEmpty)
            .map(languages => ProgrammingLanguageSelectionLine(fullInfo, languages).getDomElement()).toList
          List(createTitleLine(workbook, user), DropdownMenuControl(fullInfo, workbook, user).getDomElement(), LanguageSelectionLine(fullInfo).getDomElement()) ++
            programming ++ section ++ List(createDomToggleButton())
        }
      })

  }


  private def createDomToggleButton(): Element = div(
    cls := "workbook-header-toggle",
    onClick --> { _ => fullInfo.displayControl.updateDisplay(displayInfo => displayInfo.copy(collapsedNavigation = !displayInfo.collapsedNavigation)) },
    span(
      child <-- collapsedSignal.map { c =>
        if (c) span(text <-- laminarHelper(fullInfo).plaintextStringSignal("basic/showHeader"))
        else span(text <-- laminarHelper(fullInfo).plaintextStringSignal("basic/hideHeader"))
      }
    )
  )

  private def createTitleLine(workbook: Option[AllWorkbookInfo], user: Option[AllUserInfo]): Element = {
    if (workbook.isEmpty) {
      div(
        cls := "workbook-title-line",
        h1(text <-- laminarHelper(fullInfo).plaintextStringSignal("workbookSelection/title")),
      )
    }
    else if (user.isEmpty)
      div(
        cls := "workbook-title-line",
        h1(text <-- laminarHelper(fullInfo).plaintextStringSignal("login/titleLoginPage")),
      )
    else {
      div(
        cls := "workbook-title-line",
        h1(text <-- laminarHelper(fullInfo).plaintextStringSignal(workbook.get.loadedWorkbook.metadata.workbookTitle)),
      )
    }
  }

  // FULLSCREEN STUFF


  private lazy val fullscreenActiveElementSignal: Signal[Option[HtmlAppElement]] = fullInfo.signals.display.map(_.fullscreenElement).distinct

  private val onCloseDialog = new EventProp[dom.Event]("close")
  private val onCancelDialog = new EventProp[dom.Event]("cancel")

  private def currentAllowsOutsideDismiss: Boolean =
    fullInfo.signals.display.now().fullscreenElement match
      case Some(element) => element.dismissOnOutsideClick
      case _ => true

  private lazy val dialogElement: Element = {
    dialogTag(
      cls := "fullscreen-overlay-dialog",
      onCloseDialog --> { ev =>
        if !ev.currentTarget.asInstanceOf[dom.html.Dialog].open then fullInfo.displayControl.closeFullscreen()
      },
      // Light-dismiss (backdrop) of <dialog> — skip for editors that opt out.
      onCancelDialog --> { ev =>
        if !currentAllowsOutsideDismiss then ev.preventDefault()
      },
      laminarHelper(fullInfo).onClickedOutside { _ =>
        if currentAllowsOutsideDismiss then fullInfo.displayControl.closeFullscreen()
      },
      onMountCallback { ctx =>
        val nativeDialog = ctx.thisNode.ref.asInstanceOf[dom.html.Dialog]

        fullscreenActiveElementSignal.map(_.nonEmpty).foreach { isOpen =>
          if (isOpen && !nativeDialog.open) {
            nativeDialog.showModal()
          } else if (!isOpen && nativeDialog.open) {
            nativeDialog.close()
          }
          if isOpen then PageScrollLock.hold(nativeDialog) else PageScrollLock.release(nativeDialog)
        }(using ctx.owner)
      },
      div(
        cls("fullscreen-content-container"),
        child <-- fullscreenActiveElementSignal.map(_.map(_.getDomElement()).getOrElse(span("nothing to see here :)")))
      ),
      button(
        typ := "button",
        cls := "fullscreen-close-button",
        aria.label := "Exit full screen",
        title := "Exit full screen",
        "×",
        onClick --> (_ => fullInfo.displayControl.closeFullscreen())
      )
    )
  }

}
