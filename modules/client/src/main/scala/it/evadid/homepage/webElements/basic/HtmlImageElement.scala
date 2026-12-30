package it.evadid.homepage.webElements.basic

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.*
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId}
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.*
import it.evadid.homepage.webElements.basic.FullImage.*
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import it.evadid.workbook.elements.display.ResourceLocation

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global

/** A language-map image ([[LanguageMapContent.Image]]): the picture, with its caption below it, which also names the
  * picture (`aria-labelledby`, so that its name is the caption's text without Markdown). A changed source loads the
  * new file; nothing is observed while the element is unmounted.
  */
case class HtmlImageElement(fullInfo: FullInfo, image: Signal[LanguageMapContent.Image]) extends HtmlAppElement {

  private def message(id: LanguageMapContentId): Element = div(text <-- fullInfo.signals.textSignal(id))

  private val caption: Signal[Option[LanguageMapContent.Text]] = image.map(_.caption).distinct

  private val captionId: String = s"workbook-image-caption-${java.util.UUID.randomUUID()}"

  /** Loading, then the loaded file or its failure. */
  private val files: Signal[Loadable[FullImage]] = image.map(_.source).distinct.flatMapSwitch(source =>
    LoadableSignals.fromFuture(HtmlImageElement.file(fullInfo, source).loadData()).map(_.map(LoadedFileImage(_))))

  private def render(file: Loadable[FullImage]): Element = file match {
    case Loadable.Ready(loaded) => loaded.newDomImage.amend(aria.labelledBy <-- caption.map(_.fold("")(_ => captionId)))
    case Loadable.Pending => message(WorkbookLabel.ContentDisplay("ImageLoading"))
    case Loadable.Failed(_) => message(WorkbookLabel.ContentDisplay("MissingContent"))
  }

  override def getDomElement(): Element = figure(cls := "workbook-image",
    child <-- files.map(render),
    child.maybe <-- caption.map(_.map(text => figCaption(idAttr := captionId, WorkbookContentView.inlineText(text)))))
}

object HtmlImageElement {

  /** The file of `source`: an absolute URL, or a path in the workbook resources. */
  private def file(fullInfo: FullInfo, source: String): FileDescription = fullInfo.contentControl.fileFactory.resolve(
    if LanguageMapContent.Image.isAbsolute(source) then ResourceLocation.Absolute else ResourceLocation.WorkbookResources, source)
}
