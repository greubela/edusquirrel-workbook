package it.evadid.homepage.webElements.basic

import it.evadid.workbook.abstractions.WorkbookLabel

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.*
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId}
import it.evadid.core.datastructures.state.async.AsyncDataState
import it.evadid.core.datastructures.state.async.AsyncDataState.*
import it.evadid.distribution.command.SerializedException
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.*
import it.evadid.homepage.webElements.basic.FullImage.*
import it.evadid.workbook.elements.display.{ResourceLocation, WorkbookImageElement}

import scala.concurrent.Future
import scala.concurrent.ExecutionContext.Implicits.global
import scala.util.{Failure, Success}

/** An image whose loading states come from `images`; nothing is observed while the element is unmounted. */
case class HtmlImageElement(fullInfo: FullInfo, images: Signal[AsyncDataState[?, FullImage]], underlyingImage: Option[WorkbookImageElement] = None) extends HtmlAppElement {

  private def message(id: LanguageMapContentId): Element = div(text <-- fullInfo.signals.textSignal(id))

  def render(img: AsyncDataState[?, FullImage]): Element = img.match {
    case AsyncDataSuccess(img) => img.newDomImage
    case AsyncDataLoading(_) => message(WorkbookLabel.ContentDisplay("ImageLoading"))
    case AsyncDataFailed(_, _) => message(WorkbookLabel.ContentDisplay("MissingContent"))
  }

  /** The element ID lets workbook styles address a single figure. */
  override def getDomElement(): Element = div(cls := "workbook-image",
    underlyingImage.map(image => dataAttr("element-id") := image.elementId), child <-- images.map(render))
}

object HtmlImageElement {

  /** Loading, then the loaded file or its failure. */
  private def loading(file: Future[LoadedFile]): Signal[AsyncDataState[Nothing, FullImage]] =
    Signal.fromFuture(file.transform(Success(_))).map {
      case None => AsyncDataLoading[Nothing, FullImage]()
      case Some(Success(loaded)) => AsyncDataSuccess[Nothing, FullImage](LoadedFileImage(loaded))
      case Some(Failure(error)) => AsyncDataFailed[Nothing, FullImage](SerializedException(error), None)
    }

  def apply(fullInfo: FullInfo, fullImage: FullImage): HtmlImageElement =
    HtmlImageElement(fullInfo, Signal.fromValue(AsyncDataSuccess[Nothing, FullImage](fullImage)), None)

  def apply(fullInfo: FullInfo, fileDescription: FileDescription): HtmlImageElement =
    HtmlImageElement(fullInfo, loading(fileDescription.loadData()), None)

  /** Follows `files`: a changed file is loaded anew. */
  private def following(fullInfo: FullInfo, files: Signal[FileDescription], underlyingImage: Option[WorkbookImageElement]): HtmlImageElement =
    HtmlImageElement(fullInfo, files.flatMapSwitch(file => loading(file.loadData())), underlyingImage)

  /** A workbook image follows its language-map entry: a changed source loads the new file. */
  def apply(fullInfo: FullInfo, image: WorkbookImageElement): HtmlImageElement = image match {
    case WorkbookImageElement.LanguageMapBasedWorkbookImageElement(_, contentId, location, _, _) =>
      following(fullInfo, fullInfo.signals.textSignal(contentId).distinct.map(fullInfo.contentControl.fileFactory.resolve(location, _)), Some(image))
  }

  /** Image content: an absolute URL, or a path in the workbook resources. */
  def content(fullInfo: FullInfo, image: Signal[LanguageMapContent.Image]): HtmlImageElement =
    following(fullInfo, image.distinct.map(image => fullInfo.contentControl.fileFactory.resolve(
      if image.isAbsolute then ResourceLocation.Absolute else ResourceLocation.WorkbookResources, image.source)), None)
}
