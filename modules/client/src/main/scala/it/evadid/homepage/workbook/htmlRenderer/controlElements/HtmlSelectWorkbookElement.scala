package it.evadid.homepage.workbook.htmlRenderer.controlElements

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.{InfoUtil, LocalZone}

import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.control.startup.SitePages

import org.scalajs.dom
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.content.DigitalWorkbookCatalog
import it.evadid.workbook.content.DigitalWorkbookCatalog.{Entry, Opening, Status}

/** The catalogue uses the same localized Laminar signals as the login and app shell. It renders the sections of
  * [[DigitalWorkbookCatalog.sections]] with one card each entry: identity, topic chips, and a footer with the status and
  * how the card opens. Browsing does not require login.
  */
case class HtmlSelectWorkbookElement(fullInfo: FullInfo) extends HtmlAppElement {
  private def textFor(key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(key))

  private def textFor(key: String, values: Seq[String]): Signal[String] =
    fullInfo.signals.textSignal(LanguageMapContentId(key), values)

  private def statusLabel(status: Status): (String, Signal[String]) = status match {
    case Status.New(since) => "new" -> textFor("workbookSelection/statusNew", Seq(InfoUtil.dateFormattedInFull(since)))
    case Status.Ready => "ready" -> textFor("workbookSelection/statusReady")
    case Status.InProgress => "in-progress" -> textFor("workbookSelection/statusInProgress")
    case Status.Experimental => "experimental" -> textFor("workbookSelection/statusExperimental")
  }

  private def openingLabel(opening: Opening): Signal[String] = opening match {
    case Opening.External => textFor("workbookSelection/openingExternal")
    case Opening.Download(format) => textFor("workbookSelection/openingDownload", Seq(format))
  }

  private def card(entry: Entry, status: Status): Element = {
    val external = entry.target.inNewTab
    val (statusVariant, statusText) = statusLabel(status)
    figure(
      cls := "workbook-catalog-card",
      a(
        cls := "workbook-catalog-link",
        href := (if (external) entry.target.href else SitePages.url(entry.target.href)),
        target := (if (external) "_blank" else "_self"),
        rel := (if (external) "noopener noreferrer" else ""),
        img(src := fullInfo.contentControl.fileFactory.relativeToTechnicalResources(entry.image).asUrlString,
          alt <-- textFor(entry.titleKey)),
        div(
          cls := "workbook-catalog-caption",
          h3(text <-- textFor(entry.titleKey)),
          p(cls := "workbook-catalog-author", entry.author),
          p(cls := "workbook-catalog-description", text <-- textFor(entry.descriptionKey))
        ),
        div(
          cls := "workbook-catalog-topic",
          entry.about.audience.map(audience =>
            span(cls := "workbook-catalog-chip workbook-catalog-chip-audience", text <-- textFor(s"workbookSelection/audience${audience.key.capitalize}"))),
          entry.about.tags.map(tag => span(cls := "workbook-catalog-chip", text <-- textFor(s"workbookSelection/tag${tag.key.capitalize}")))
        ),
        div(
          cls := "workbook-catalog-footer",
          span(cls := s"workbook-catalog-status workbook-catalog-status-$statusVariant", text <-- statusText),
          entry.opening.map(opening => span(cls := "workbook-catalog-opening", text <-- openingLabel(opening)))
        )
      )
    )
  }

  private lazy val domElement: Element = {
    val today = LocalZone.today()
    sectionTag(
      cls := "workbook-catalog",
      // A body class instead of `body:has(.workbook-catalog)`: root :has() rules restyle the page on every DOM change.
      onMountCallback(_ => dom.document.body.classList.add(HtmlSelectWorkbookElement.catalogShownClass)),
      onUnmountCallback(_ => dom.document.body.classList.remove(HtmlSelectWorkbookElement.catalogShownClass)),
      div(cls := "workbook-catalog-intro", p(text <-- textFor("workbookSelection/introduction"))),
      DigitalWorkbookCatalog.sections(today).flatMap { (section, entries) =>
        Seq(
          div(cls := "workbook-catalog-heading",
            h2(text <-- textFor(s"workbookSelection/${section}Title")),
            p(text <-- textFor(s"workbookSelection/${section}Description"))),
          div(cls := "workbook-catalog-grid", entries.map(entry => card(entry, entry.status(today))))
        )
      },
      p(cls := "workbook-catalog-owner", text <-- textFor("workbookSelection/owner"))
    )
  }

  override def getDomElement(): Element = domElement
}

object HtmlSelectWorkbookElement {
  val catalogShownClass = "workbook-catalog-shown"
}
