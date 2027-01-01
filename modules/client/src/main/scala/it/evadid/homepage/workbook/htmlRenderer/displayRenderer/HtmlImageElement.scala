package it.evadid.homepage.workbook.htmlRenderer.displayRenderer

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.*
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId}
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.*
import it.evadid.homepage.webElements.basic.FullImage
import it.evadid.homepage.webElements.basic.FullImage.*
import it.evadid.workbook.elements.display.ResourceLocation

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

/** A language-map image ([[LanguageMapContent.Image]]): the picture and below it, in one line, its caption with its credit in
  * brackets, or the labelled credit alone. The caption also names the picture (`aria-labelledby`, so that its name is
  * the caption's text without Markdown); the credit is what its copyright knows ([[CopyrightInfo.credit]]), linked to
  * its source. A changed source loads the new file;
  * nothing is observed while the element is unmounted. An `overlay` lies exactly over the picture at every size.
  */
case class HtmlImageElement(fullInfo: FullInfo, image: Signal[LanguageMapContent.Image],
    overlay: Option[HtmlImageElement.Overlay] = None) extends HtmlAppElement {

  private def message(id: LanguageMapContentId): Element = div(text <-- fullInfo.signals.textSignal(id))

  private val caption: Signal[Option[LanguageMapContent.Text]] = image.map(_.caption).distinct

  private val copyright: Signal[CopyrightInfo] = image.map(_.copyright).distinct

  /** Author and licence with the address they link to, none where the copyright knows neither. */
  private val credit: Signal[Option[(String, Option[String])]] =
    copyright.combineWith(fullInfo.signals.textSignal(WorkbookLabel.ContentDisplay("ImageByAi"))).map((copyright, byAi) =>
      copyright.credit(aiGenerated = byAi).map(_ -> copyright.source)).distinct

  private def creditElement(credit: String, source: Option[String]): Element =
    source.fold[Element](span(credit))(address => a(href := address, target := "_blank", rel := "noopener noreferrer", credit))

  private def captionElement(caption: LanguageMapContent.Text): Element = span(idAttr := captionId, WorkbookContentView.inlineText(caption))

  /** The line below the picture, none without caption and credit. */
  private def line(caption: Option[LanguageMapContent.Text], credit: Option[(String, Option[String])]): Option[Element] =
    (caption, credit.map(creditElement)) match {
      case (Some(caption), Some(credit)) => Some(figCaption(captionElement(caption), " (", credit, ")"))
      case (Some(caption), None) => Some(figCaption(captionElement(caption)))
      case (None, Some(credit)) => Some(figCaption(text <-- fullInfo.signals.textSignal(WorkbookLabel.ContentDisplay("ImageCredit")), " ", credit))
      case (None, None) => None
    }

  private val captionId: String = s"workbook-image-caption-${java.util.UUID.randomUUID()}"

  /** Loading, then the loaded file or its failure. */
  private val files: Signal[Loadable[FullImage]] = image.map(_.source).distinct.flatMapSwitch(source =>
    LoadableSignals.fromFuture(HtmlImageElement.file(fullInfo, source).loadData()).map(_.map(LoadedFileImage(_))))

  private def render(file: Loadable[FullImage]): Element = file match {
    case Loadable.Ready(loaded) =>
      val picture = loaded.newDomImage.amend(aria.labelledBy <-- caption.map(_.fold("")(_ => captionId)))
      overlay.fold[Element](picture)(over => div(cls := "workbook-image__overlaid",
        inContext(shown => onClick --> { event =>
          val rect = shown.ref.getBoundingClientRect()
          over.clicked((event.clientX - rect.left) / rect.width, (event.clientY - rect.top) / rect.height)
        }), picture, over.content()))
    case Loadable.Pending => message(WorkbookLabel.ContentDisplay("ImageLoading"))
    case Loadable.Failed(_) => message(WorkbookLabel.ContentDisplay("MissingContent"))
  }

  override def getDomElement(): Element = figure(cls := "workbook-image",
    child <-- files.map(render),
    child.maybe <-- caption.combineWith(credit).map(line))
}

object HtmlImageElement {
  /** What lies over a picture: `content`, built for each loaded file, and what a click on the picture does (`clicked`,
    * at fractions of its width and height). Parts of the content with a click of their own stop its propagation.
    */
  final case class Overlay(content: () => Element, clicked: (Double, Double) => Unit)

  /** The file of `source`: an absolute URL, or a path in the workbook resources. */
  private def file(fullInfo: FullInfo, source: String): FileDescription = fullInfo.contentControl.fileFactory.resolve(
    if LanguageMapContent.Image.isAbsolute(source) then ResourceLocation.Absolute else ResourceLocation.WorkbookResources, source)
}
